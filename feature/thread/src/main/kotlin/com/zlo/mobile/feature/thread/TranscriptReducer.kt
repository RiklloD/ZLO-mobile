package com.zlo.mobile.feature.thread

import com.zlo.mobile.core.model.ATTACHMENTS_ONLY_CONTENT
import com.zlo.mobile.core.model.CapabilityActivityView
import com.zlo.mobile.core.model.CapabilityPreviewPayload
import com.zlo.mobile.core.model.GateDetailItem
import com.zlo.mobile.core.model.GatePromptView
import com.zlo.mobile.core.model.LandedDelivery
import com.zlo.mobile.core.model.MessageKind
import com.zlo.mobile.core.model.MessageStatus
import com.zlo.mobile.core.model.TaskView
import com.zlo.mobile.core.model.ThreadStreamEvent
import com.zlo.mobile.core.model.TimelineMessage
import com.zlo.mobile.core.model.TimelineSteerMark
import com.zlo.mobile.core.model.ZloJson
import com.zlo.mobile.feature.thread.markdown.MarkdownBlockCache
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Everything the transcript is derived from. */
data class TranscriptInput(
    val messages: List<TimelineMessage> = emptyList(),
    val steerMarks: List<TimelineSteerMark> = emptyList(),
    val tasks: List<TaskView> = emptyList(),
    val live: LiveTurnState = LiveTurnState(),
    /** The run the queue/stream says is in flight right now, if any. */
    val activeRunId: String? = null,
    val runActive: Boolean = false,
    /** True while older timeline pages are still unloaded (`next_cursor != null`). */
    val hasOlderHistory: Boolean = false,
)

/**
 * Pure transcript reduction: durable timeline rows + live SSE state + tasks
 * → a stable list of [TranscriptItem]s. No Android, no coroutines; safe to
 * call from any dispatcher and fully unit-tested.
 */
object TranscriptReducer {

    // ------------------------------------------------------------ timeline

    /** Merge a freshly fetched page into what we already hold (incoming wins). */
    fun mergeMessages(existing: List<TimelineMessage>, incoming: List<TimelineMessage>): List<TimelineMessage> {
        if (existing.isEmpty()) return incoming.sortedBy { it.sequence }
        val byId = LinkedHashMap<String, TimelineMessage>(existing.size + incoming.size)
        for (m in existing) byId[m.messageId] = m
        for (m in incoming) byId[m.messageId] = m
        return byId.values.sortedBy { it.sequence }
    }

    fun reduce(input: TranscriptInput, cache: MarkdownBlockCache): List<TranscriptItem> {
        val marks = input.steerMarks.associateBy { it.messageId }
        val rows = input.messages
            .asReversed().distinctBy { it.messageId }.asReversed()
            .sortedBy { it.sequence }
            .filter { it.isVisibleInTranscript }
        val live = reconcile(input.live, rows)

        val items = ArrayList<TranscriptItem>(rows.size + 4)
        var group: GroupBuilder? = null
        fun flush() {
            group?.let { items += it.build(running = false) }
            group = null
        }

        for (m in rows) {
            val isWork = m.kind == MessageKind.CAPABILITY_DISPLAY_PREVIEW ||
                (m.kind == MessageKind.ASSISTANT && m.commentary)
            if (isWork) {
                val g = group
                if (g != null && g.runId != m.turnRunId) flush()
                val target = group ?: GroupBuilder("work:${m.messageId}", m.turnRunId).also { group = it }
                if (m.kind == MessageKind.CAPABILITY_DISPLAY_PREVIEW) {
                    target.upsert(parsePreview(m.content, m.messageId))
                } else {
                    m.content?.trim()?.takeIf { it.isNotEmpty() }?.let { target.commentary += it }
                }
                continue
            }
            flush()
            when (m.kind) {
                MessageKind.USER -> {
                    val text = userText(m.content, m.attachments.isNotEmpty())
                    if (text == null && m.attachments.isEmpty()) continue
                    val mark = marks[m.messageId]
                    items += TranscriptItem.UserBubble(
                        id = m.messageId,
                        text = text,
                        attachments = m.attachments,
                        steerAnnotation = m.steer ?: mark?.steer,
                        steerNotices = m.steerNotices.ifEmpty { mark?.notices.orEmpty() },
                        timestamp = m.createdAt,
                        turnRunId = m.turnRunId,
                    )
                }
                MessageKind.ASSISTANT -> {
                    val content = m.content.orEmpty()
                    items += TranscriptItem.AssistantMessage(
                        id = m.messageId,
                        markdownBlocks = cache.parse(content),
                        isStreaming = m.status == MessageStatus.DRAFT,
                        timestamp = m.createdAt,
                        turnRunId = m.turnRunId,
                        rawText = content,
                    )
                    val notices = m.steerNotices.ifEmpty { marks[m.messageId]?.notices.orEmpty() }
                    if (notices.isNotEmpty()) {
                        items += TranscriptItem.SystemNotice(
                            id = "steer-notice:${m.messageId}",
                            text = steerNoticeText(notices.map { it.text.ifBlank { it.content.ifBlank { it.title } } }),
                            tone = NoticeTone.WARNING,
                            turnRunId = m.turnRunId,
                        )
                    }
                }
                else -> {
                    val text = m.content?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        items += TranscriptItem.SystemNotice(m.messageId, text, NoticeTone.NEUTRAL, m.turnRunId)
                    }
                }
            }
        }
        flush()

        mergeLive(items, live, cache)
        markRunning(items, input, live)
        return injectSubagents(items, input.tasks, input.hasOlderHistory)
    }

    internal fun userText(content: String?, hasAttachments: Boolean): String? {
        val trimmed = content?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed == ATTACHMENTS_ONLY_CONTENT) return null
        // Some gateways append the sentinel to an otherwise empty caption.
        if (hasAttachments && trimmed.contains(ATTACHMENTS_ONLY_CONTENT)) {
            return trimmed.replace(ATTACHMENTS_ONLY_CONTENT, "").trim().ifEmpty { null }
        }
        return content
    }

    private fun steerNoticeText(texts: List<String>): String {
        val shown = texts.filter { it.isNotBlank() }
        return if (shown.isEmpty()) {
            "Steer delivery not confirmed before the run stopped."
        } else {
            "Steer delivery not confirmed: " + shown.joinToString(" · ") { "“${it.trim().take(140)}”" }
        }
    }

    private class GroupBuilder(val id: String, val runId: String?) {
        val commentary = ArrayList<String>()
        val tools = LinkedHashMap<String, ToolActivity>()

        fun upsert(tool: ToolActivity) {
            val prev = tools[tool.key]
            tools[tool.key] = if (prev == null) tool else mergeTool(prev, tool)
        }

        fun build(running: Boolean): TranscriptItem.WorkGroup {
            val list = tools.values.toList()
            val isRunning = running || list.any { it.status == ToolStatus.RUNNING }
            return TranscriptItem.WorkGroup(
                id = id,
                turnRunId = runId,
                commentaryTexts = commentary.toList(),
                toolActivities = list,
                isRunning = isRunning,
                summaryLabel = summaryLabel(list, commentary.size, isRunning),
            )
        }
    }

    /** Durable/terminal information wins over a stale "running" from either side. */
    private fun mergeTool(prev: ToolActivity, next: ToolActivity): ToolActivity {
        val status = when {
            next.status != ToolStatus.RUNNING -> next.status
            prev.status != ToolStatus.RUNNING -> prev.status
            else -> ToolStatus.RUNNING
        }
        return next.copy(
            capabilityId = next.capabilityId.ifBlank { prev.capabilityId },
            inputSummary = next.inputSummary ?: prev.inputSummary,
            outputPreview = next.outputPreview ?: prev.outputPreview,
            summary = next.summary ?: prev.summary,
            invocationId = next.invocationId ?: prev.invocationId,
            status = status,
        )
    }

    // ------------------------------------------------------------ previews

    /** Safe `CapabilityPreviewPayload` parse with a readable fallback. */
    fun parsePreview(content: String?, fallbackKey: String): ToolActivity {
        val raw = content?.trim().orEmpty()
        val payload = runCatching {
            val element = ZloJson.instance.parseToJsonElement(raw)
            val obj = (element as? JsonObject)?.let { o -> (o["preview"] as? JsonObject) ?: o }
                ?: return@runCatching null
            ZloJson.instance.decodeFromJsonElement(CapabilityPreviewPayload.serializer(), obj)
        }.getOrNull()
        if (payload == null || payload.capabilityId.isBlank()) {
            return ToolActivity(
                key = fallbackKey,
                capabilityId = payload?.capabilityId?.takeIf { it.isNotBlank() } ?: "tool",
                outputPreview = if (payload == null) raw.take(600).ifEmpty { null } else payload.outputPreview,
                summary = payload?.summary,
                inputSummary = payload?.inputSummary,
                status = toolStatusOf(payload?.status, payload?.errorKind, default = ToolStatus.DONE),
            )
        }
        return ToolActivity(
            key = payload.invocationId?.takeIf { it.isNotBlank() } ?: fallbackKey,
            capabilityId = payload.capabilityId,
            inputSummary = payload.inputSummary,
            outputPreview = payload.outputPreview,
            summary = payload.summary,
            status = toolStatusOf(payload.status, payload.errorKind, default = ToolStatus.DONE),
            invocationId = payload.invocationId,
        )
    }

    fun toolStatusOf(status: String?, errorKind: String? = null, default: ToolStatus): ToolStatus {
        if (!errorKind.isNullOrBlank()) return ToolStatus.FAILED
        return when (status?.lowercase()?.trim()) {
            null, "" -> default
            "running", "started", "starting", "in_progress", "pending", "executing", "awaiting_approval" -> ToolStatus.RUNNING
            "failed", "error", "errored", "denied", "declined", "timed_out", "timeout", "cancelled", "canceled" -> ToolStatus.FAILED
            else -> ToolStatus.DONE
        }
    }

    fun summaryLabel(tools: List<ToolActivity>, commentaryCount: Int, running: Boolean): String {
        if (running) {
            val current = tools.lastOrNull { it.status == ToolStatus.RUNNING } ?: tools.lastOrNull()
            return when {
                current != null && tools.size > 1 -> "Running ${current.displayName} · ${tools.size} tools"
                current != null -> "Running ${current.displayName}"
                else -> "Thinking…"
            }
        }
        if (tools.isEmpty()) {
            return if (commentaryCount == 1) "1 note" else "$commentaryCount notes"
        }
        val names = tools.map { it.displayName }.distinct()
        val shown = names.take(3).joinToString(", ")
        val more = if (names.size > 3) " +${names.size - 3}" else ""
        val failed = tools.count { it.status == ToolStatus.FAILED }
        val failedLabel = if (failed > 0) " · $failed failed" else ""
        val noun = if (tools.size == 1) "tool" else "tools"
        return "Ran ${tools.size} $noun · $shown$more$failedLabel"
    }

    // ------------------------------------------------------------ live SSE

    private val TERMINAL_RUN_STATUSES = setOf(
        "completed", "complete", "succeeded", "done", "finished", "failed", "cancelled", "canceled", "interrupted",
    )

    /** Folds one SSE frame into the live state. Unknown frame types are ignored. */
    fun applyFrame(state: LiveTurnState, frame: ThreadStreamEvent.Frame): LiveTurnState {
        return when (frame.type) {
            "keep_alive" -> state
            "accepted" -> {
                val ack = frame.ack
                val runId = ack?.runId?.takeIf { it.isNotBlank() }
                val started = ack != null && ack.landed() == LandedDelivery.STARTED
                if (runId != null && started && runId != state.turnRunId) {
                    LiveTurnState(turnRunId = runId, refreshHint = state.refreshHint + 1)
                } else {
                    state.copy(refreshHint = state.refreshHint + 1)
                }
            }
            "running" -> {
                val p = frame.progress ?: return state
                val s = forRun(state, p.turnRunId)
                val draft = p.delta?.let { s.draftText + it } ?: p.text ?: s.draftText
                s.copy(draftText = draft, progressSummary = p.summary ?: s.progressSummary)
            }
            "capability_progress" -> {
                val p = frame.progress ?: return state
                val s = forRun(state, p.turnRunId)
                s.copy(progressSummary = p.summary ?: p.text ?: s.progressSummary)
            }
            "capability_activity" -> {
                val a = frame.activity ?: return state
                val s = forRun(state, a.turnRunId)
                s.copy(activities = upsertActivity(s.activities, activityOf(a)))
            }
            "capability_display_preview" -> {
                val preview = frame.rawPayload["preview"] as? JsonObject ?: return state
                val runId = (preview["turn_run_id"] as? JsonPrimitive)?.contentOrNull
                val s = forRun(state, runId)
                val tool = parsePreview(preview.toString(), "live-preview:${s.activities.size}")
                s.copy(activities = upsertActivity(s.activities, tool))
            }
            "gate" -> {
                val g = frame.gate ?: return state
                forRun(state, g.turnRunId).copy(gate = g)
            }
            "auth_required" -> state.copy(refreshHint = state.refreshHint + 1)
            "final_reply" -> {
                val r = frame.finalReply ?: return state
                val s = forRun(state, r.turnRunId)
                s.copy(
                    finalReply = r,
                    draftText = "",
                    gate = null,
                    activities = s.activities.map { settle(it) },
                    refreshHint = s.refreshHint + 1,
                )
            }
            "cancelled" -> state.copy(
                terminal = RunTerminal.CANCELLED,
                terminalMessage = null,
                gate = null,
                activities = state.activities.map { settle(it) },
                refreshHint = state.refreshHint + 1,
            )
            "failed" -> {
                val runState = frame.rawPayload["run_state"] as? JsonObject
                val message = runState?.string("failure_summary") ?: runState?.string("error")
                state.copy(
                    terminal = RunTerminal.FAILED,
                    terminalMessage = message,
                    gate = null,
                    activities = state.activities.map { settle(it, failed = true) },
                    refreshHint = state.refreshHint + 1,
                )
            }
            "projection_snapshot", "projection_update" -> {
                val st = frame.rawPayload["state"] as? JsonObject ?: return state
                applyProjection(state, st, snapshot = frame.type == "projection_snapshot")
            }
            else -> state
        }
    }

    private fun forRun(state: LiveTurnState, runId: String?): LiveTurnState {
        val id = runId?.takeIf { it.isNotBlank() } ?: return state
        if (state.turnRunId == null) return state.copy(turnRunId = id)
        if (state.turnRunId == id) return state
        return LiveTurnState(turnRunId = id, refreshHint = state.refreshHint + 1)
    }

    private fun settle(tool: ToolActivity, failed: Boolean = false): ToolActivity =
        if (tool.status == ToolStatus.RUNNING) tool.copy(status = if (failed) ToolStatus.FAILED else ToolStatus.DONE) else tool

    private fun activityOf(a: CapabilityActivityView): ToolActivity = ToolActivity(
        key = a.invocationId?.takeIf { it.isNotBlank() } ?: "live:${a.capabilityId}:${a.inputSummary.orEmpty().hashCode()}",
        capabilityId = a.capabilityId,
        inputSummary = a.inputSummary,
        outputPreview = a.outputPreview,
        summary = a.summary,
        status = toolStatusOf(a.status, null, default = ToolStatus.RUNNING),
        invocationId = a.invocationId,
    )

    private fun upsertActivity(list: List<ToolActivity>, tool: ToolActivity): List<ToolActivity> {
        val idx = list.indexOfFirst { it.key == tool.key }
        if (idx < 0) return list + tool
        return list.toMutableList().also { it[idx] = mergeTool(it[idx], tool) }
    }

    private fun applyProjection(state: LiveTurnState, st: JsonObject, snapshot: Boolean): LiveTurnState {
        val items = st["items"] as? JsonArray ?: return state
        var s = state
        var sawOpenGate = false
        var bump = snapshot
        for (element in items) {
            val (kind, body) = projectionItem(element) ?: continue
            val runId = body.string("run_id") ?: body.string("turn_run_id")
            when (kind) {
                "text" -> {
                    val text = body.string("body") ?: continue
                    val finalized = body.bool("finalized")
                    if (finalized) {
                        bump = true
                        continue
                    }
                    s = forRun(s, runId)
                    if (body.bool("narration")) {
                        val id = body.string("id") ?: "narration:${s.commentary.size}"
                        val entry = LiveText(id, text)
                        val idx = s.commentary.indexOfFirst { it.id == id }
                        s = s.copy(commentary = if (idx < 0) s.commentary + entry else s.commentary.toMutableList().also { it[idx] = entry })
                        if (s.draftText == text) s = s.copy(draftText = "")
                    } else {
                        s = s.copy(draftText = text)
                    }
                }
                "capability_activity" -> {
                    val view = runCatching {
                        ZloJson.instance.decodeFromJsonElement(CapabilityActivityView.serializer(), body)
                    }.getOrNull() ?: continue
                    s = forRun(s, view.turnRunId.ifBlank { runId })
                    s = s.copy(activities = upsertActivity(s.activities, activityOf(view)))
                }
                "gate" -> {
                    val ref = body.string("gate_ref").orEmpty()
                    if (body.bool("closed")) {
                        if (s.gate?.gateRef == ref) s = s.copy(gate = null)
                        continue
                    }
                    sawOpenGate = true
                    s = forRun(s, runId)
                    val reason = body.string("reason")
                    s = s.copy(
                        gate = GatePromptView(
                            turnRunId = runId.orEmpty(),
                            gateRef = ref,
                            gateKind = body.string("gate_kind"),
                            title = body.string("headline") ?: "Approval required",
                            summary = body.string("body") ?: reason,
                            capabilityId = body.string("capability_id"),
                            allowAlways = body.bool("allow_always"),
                            details = if (reason != null && body.string("body") != null) {
                                listOf(GateDetailItem("Why", reason))
                            } else {
                                emptyList()
                            },
                        ),
                    )
                }
                "run_status" -> {
                    val status = body.string("status")?.lowercase().orEmpty()
                    if (status in TERMINAL_RUN_STATUSES && (runId == null || runId == s.turnRunId)) {
                        bump = true
                        s = when (status) {
                            "failed" -> s.copy(
                                terminal = RunTerminal.FAILED,
                                terminalMessage = body.string("failure_summary"),
                                gate = null,
                                activities = s.activities.map { settle(it, failed = true) },
                            )
                            "cancelled", "canceled", "interrupted" -> s.copy(
                                terminal = RunTerminal.CANCELLED,
                                gate = null,
                                activities = s.activities.map { settle(it) },
                            )
                            else -> s.copy(gate = null, activities = s.activities.map { settle(it) })
                        }
                    }
                }
            }
        }
        if (snapshot && !sawOpenGate && s.gate != null) s = s.copy(gate = null)
        return if (bump) s.copy(refreshHint = s.refreshHint + 1) else s
    }

    /** Accepts both `{"gate": {...}}` (externally tagged) and `{"type": "gate", ...}`. */
    private fun projectionItem(element: JsonElement): Pair<String, JsonObject>? {
        val obj = element as? JsonObject ?: return null
        obj.string("type")?.let { return it to obj }
        obj.string("kind")?.let { if (obj.size > 1) return it to obj }
        if (obj.size == 1) {
            val (key, value) = obj.entries.first()
            return (value as? JsonObject)?.let { key to it }
        }
        return null
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull == true

    /**
     * Drops whatever the durable timeline has caught up with, so a refetch
     * never shows the same reply or tool twice.
     */
    fun reconcile(state: LiveTurnState, messages: List<TimelineMessage>): LiveTurnState {
        val run = state.turnRunId ?: return state
        if (state.isEmpty) return state
        val ofRun = messages.filter { it.turnRunId == run && it.isVisibleInTranscript }
        if (ofRun.isEmpty()) return state

        var s = state
        val hasFinal = ofRun.any {
            it.kind == MessageKind.ASSISTANT && !it.commentary && it.status != MessageStatus.DRAFT
        }
        if (hasFinal) s = s.copy(draftText = "", finalReply = null)

        val durableTools = ofRun.filter { it.kind == MessageKind.CAPABILITY_DISPLAY_PREVIEW }
            .map { parsePreview(it.content, it.messageId) }
        if (durableTools.isNotEmpty() && s.activities.isNotEmpty()) {
            val durableKeys = durableTools.mapNotNull { it.invocationId }.toSet()
            s = s.copy(
                activities = s.activities.filter { a ->
                    when {
                        a.invocationId != null -> a.invocationId !in durableKeys
                        else -> a.status == ToolStatus.RUNNING
                    }
                },
            )
        }

        val durableCommentary = ofRun.filter { it.kind == MessageKind.ASSISTANT && it.commentary }
            .mapNotNull { it.content?.trim() }.toSet()
        if (durableCommentary.isNotEmpty() && s.commentary.isNotEmpty()) {
            s = s.copy(commentary = s.commentary.filter { it.text.trim() !in durableCommentary })
        }

        if (s.terminal != null && ofRun.any { it.kind == MessageKind.SYSTEM }) {
            s = s.copy(terminal = null, terminalMessage = null)
        }
        return s
    }

    private fun mergeLive(items: MutableList<TranscriptItem>, live: LiveTurnState, cache: MarkdownBlockCache) {
        val run = live.turnRunId ?: return
        if (live.activities.isNotEmpty() || live.commentary.isNotEmpty()) {
            val idx = items.indexOfLast { it is TranscriptItem.WorkGroup && it.turnRunId == run }
            val tail = idx >= 0 && items.subList(idx + 1, items.size).none {
                it is TranscriptItem.AssistantMessage && it.turnRunId == run
            }
            val builder: GroupBuilder
            if (tail) {
                val existing = items[idx] as TranscriptItem.WorkGroup
                builder = GroupBuilder(existing.id, run)
                builder.commentary += existing.commentaryTexts
                existing.toolActivities.forEach { builder.tools[it.key] = it }
            } else {
                builder = GroupBuilder("live-work:$run", run)
            }
            live.commentary.forEach { c -> if (c.text.trim() !in builder.commentary) builder.commentary += c.text.trim() }
            live.activities.forEach { builder.upsert(it) }
            val built = builder.build(running = false)
            if (tail) items[idx] = built else items += built
        }

        val text = live.finalReply?.text?.takeIf { it.isNotBlank() } ?: live.draftText
        if (text.isNotBlank()) {
            val streaming = live.finalReply == null
            val draftIdx = items.indexOfLast {
                it is TranscriptItem.AssistantMessage && it.turnRunId == run && it.isStreaming
            }
            if (draftIdx >= 0) {
                val existing = items[draftIdx] as TranscriptItem.AssistantMessage
                if (text.length >= existing.rawText.length) {
                    items[draftIdx] = existing.copy(
                        markdownBlocks = cache.parse(text),
                        isStreaming = streaming,
                        rawText = text,
                    )
                }
            } else {
                items += TranscriptItem.AssistantMessage(
                    id = "live:$run",
                    markdownBlocks = cache.parse(text),
                    isStreaming = streaming,
                    timestamp = live.finalReply?.generatedAt,
                    turnRunId = run,
                    rawText = text,
                )
            }
        }

        if (live.terminal != null) {
            items += TranscriptItem.SystemNotice(
                id = "live-terminal:$run",
                text = when (live.terminal) {
                    RunTerminal.CANCELLED -> "Run stopped."
                    RunTerminal.FAILED -> live.terminalMessage?.let { "Run failed: $it" } ?: "Run failed."
                },
                tone = if (live.terminal == RunTerminal.FAILED) NoticeTone.ERROR else NoticeTone.NEUTRAL,
                turnRunId = run,
            )
        }
    }

    /** A run's last work group is "running" while that run is still in flight. */
    private fun markRunning(items: MutableList<TranscriptItem>, input: TranscriptInput, live: LiveTurnState) {
        val activeRun = when {
            input.runActive && input.activeRunId != null -> input.activeRunId
            live.isActive -> live.turnRunId
            else -> null
        } ?: return
        val idx = items.indexOfLast { it is TranscriptItem.WorkGroup && it.turnRunId == activeRun }
        if (idx < 0) return
        val answered = items.subList(idx + 1, items.size).any {
            it is TranscriptItem.AssistantMessage && it.turnRunId == activeRun && !it.isStreaming
        }
        if (answered) return
        val g = items[idx] as TranscriptItem.WorkGroup
        if (!g.isRunning) {
            items[idx] = g.copy(isRunning = true, summaryLabel = summaryLabel(g.toolActivities, g.commentaryTexts.size, true))
        }
    }

    private fun injectSubagents(
        items: List<TranscriptItem>,
        tasks: List<TaskView>,
        hasOlderHistory: Boolean,
    ): List<TranscriptItem> {
        if (tasks.isEmpty()) return items
        val anchored = HashMap<Int, MutableList<TaskView>>()
        val bottom = ArrayList<TaskView>()
        for (task in tasks.distinctBy { it.taskId }.sortedBy { it.createdAt }) {
            val run = task.parentRunId?.takeIf { it.isNotBlank() }
            var anchor = -1
            if (run != null) {
                anchor = items.indexOfLast { it is TranscriptItem.WorkGroup && it.turnRunId == run }
                if (anchor < 0) anchor = items.indexOfLast { it.turnRunId == run }
            }
            when {
                anchor >= 0 -> anchored.getOrPut(anchor) { ArrayList() } += task
                // Probably anchored in an unloaded older page: wait for "Load earlier"
                // rather than piling finished cards at the bottom.
                run != null && hasOlderHistory && !task.status.isLive -> Unit
                else -> bottom += task
            }
        }
        val out = ArrayList<TranscriptItem>(items.size + tasks.size)
        items.forEachIndexed { index, item ->
            out += item
            anchored[index]?.forEach { out += TranscriptItem.SubagentCard(it) }
        }
        bottom.forEach { out += TranscriptItem.SubagentCard(it) }
        return out
    }
}
