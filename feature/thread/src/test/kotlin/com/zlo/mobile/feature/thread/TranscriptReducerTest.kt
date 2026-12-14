package com.zlo.mobile.feature.thread

import com.zlo.mobile.core.model.ATTACHMENTS_ONLY_CONTENT
import com.zlo.mobile.core.model.AttachmentView
import com.zlo.mobile.core.model.CapabilityActivityView
import com.zlo.mobile.core.model.FinalReplyView
import com.zlo.mobile.core.model.GatePromptView
import com.zlo.mobile.core.model.MessageKind
import com.zlo.mobile.core.model.MessageStatus
import com.zlo.mobile.core.model.ProgressUpdateView
import com.zlo.mobile.core.model.SteerAnnotation
import com.zlo.mobile.core.model.SteerNoticeView
import com.zlo.mobile.core.model.SubmitAck
import com.zlo.mobile.core.model.SubmitDelivery
import com.zlo.mobile.core.model.TaskProgress
import com.zlo.mobile.core.model.TaskStatus
import com.zlo.mobile.core.model.TaskView
import com.zlo.mobile.core.model.ThreadStreamEvent
import com.zlo.mobile.core.model.TimelineMessage
import com.zlo.mobile.core.model.TimelineSteerMark
import com.zlo.mobile.feature.thread.markdown.MarkdownBlock
import com.zlo.mobile.feature.thread.markdown.MarkdownBlockCache
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptReducerTest {

    private var seq = 0L
    private fun msg(
        id: String,
        kind: MessageKind,
        content: String?,
        run: String? = "run-1",
        status: MessageStatus = MessageStatus.FINALIZED,
        commentary: Boolean = false,
        attachments: List<AttachmentView> = emptyList(),
        steer: SteerAnnotation? = null,
        notices: List<SteerNoticeView> = emptyList(),
    ) = TimelineMessage(
        messageId = id,
        sequence = ++seq,
        kind = kind,
        status = status,
        turnRunId = run,
        content = content,
        attachments = attachments,
        steer = steer,
        steerNotices = notices,
        commentary = commentary,
    )

    private fun preview(id: String, capability: String, status: String = "completed", invocation: String? = null, run: String = "run-1") =
        msg(
            id,
            MessageKind.CAPABILITY_DISPLAY_PREVIEW,
            buildString {
                append("{\"capability_id\":\"$capability\",\"status\":\"$status\",\"input_summary\":\"in-$id\"")
                if (invocation != null) append(",\"invocation_id\":\"$invocation\"")
                append("}")
            },
            run = run,
        )

    private fun reduce(
        messages: List<TimelineMessage>,
        tasks: List<TaskView> = emptyList(),
        live: LiveTurnState = LiveTurnState(),
        running: Boolean = false,
        activeRun: String? = null,
        marks: List<TimelineSteerMark> = emptyList(),
        hasOlder: Boolean = false,
        cache: MarkdownBlockCache = MarkdownBlockCache(),
    ) = TranscriptReducer.reduce(
        TranscriptInput(messages, marks, tasks, live, activeRun, running, hasOlder),
        cache,
    )

    private fun frame(type: String, json: String = "{}", block: (ThreadStreamEvent.Frame) -> ThreadStreamEvent.Frame = { it }) =
        block(ThreadStreamEvent.Frame(cursor = null, type = type, rawPayload = Json.parseToJsonElement(json).jsonObject))

    // ----------------------------------------------------------- folding

    @Test
    fun foldsConsecutivePreviewsAndCommentaryIntoOneWorkGroup() {
        val items = reduce(
            listOf(
                msg("u1", MessageKind.USER, "Fix the build"),
                msg("c1", MessageKind.ASSISTANT, "Let me look at the files.", commentary = true),
                preview("p1", "cli.read_file"),
                preview("p2", "cli.edit_file"),
                msg("c2", MessageKind.ASSISTANT, "Now running tests.", commentary = true),
                preview("p3", "cli.read_file"),
                preview("p4", "cli.bash"),
                msg("a1", MessageKind.ASSISTANT, "Done — the build is green."),
            ),
        )
        assertEquals(3, items.size)
        assertTrue(items[0] is TranscriptItem.UserBubble)
        val group = items[1] as TranscriptItem.WorkGroup
        assertEquals("work:c1", group.id)
        assertEquals(listOf("Let me look at the files.", "Now running tests."), group.commentaryTexts)
        assertEquals(4, group.toolActivities.size)
        assertFalse(group.isRunning)
        assertEquals("Ran 4 tools · read_file, edit_file, bash", group.summaryLabel)
        val answer = items[2] as TranscriptItem.AssistantMessage
        assertFalse(answer.isStreaming)
        assertTrue(answer.markdownBlocks.first() is MarkdownBlock.Paragraph)
    }

    @Test
    fun workGroupsSplitAcrossRunsAndAroundUserMessages() {
        val items = reduce(
            listOf(
                preview("p1", "read_file", run = "run-1"),
                preview("p2", "write_file", run = "run-2"),
                msg("u1", MessageKind.USER, "steer", run = "run-2"),
                preview("p3", "bash", run = "run-2"),
            ),
        )
        assertEquals(listOf("work:p1", "work:p2", "u1", "work:p3"), items.map { it.id })
    }

    @Test
    fun malformedPreviewFallsBackSafely() {
        val items = reduce(listOf(msg("p1", MessageKind.CAPABILITY_DISPLAY_PREVIEW, "not json {")))
        val group = items.single() as TranscriptItem.WorkGroup
        val tool = group.toolActivities.single()
        assertEquals("tool", tool.capabilityId)
        assertEquals("not json {", tool.outputPreview)
        assertEquals("Ran 1 tool · tool", group.summaryLabel)
    }

    @Test
    fun previewNestedUnderPreviewKeyAndErrorKindIsFailed() {
        val tool = TranscriptReducer.parsePreview(
            """{"preview":{"capability_id":"mcp__github__search","error_kind":"timeout","invocation_id":"inv-9"}}""",
            "fallback",
        )
        assertEquals("search", tool.displayName)
        assertEquals("inv-9", tool.key)
        assertEquals(ToolStatus.FAILED, tool.status)
    }

    @Test
    fun summaryLabelTruncatesAndCountsFailures() {
        val tools = listOf("a", "b", "c", "d", "e").mapIndexed { i, n ->
            ToolActivity("k$i", "cli.$n", status = if (i == 0) ToolStatus.FAILED else ToolStatus.DONE)
        }
        assertEquals("Ran 5 tools · a, b, c +2 · 1 failed", TranscriptReducer.summaryLabel(tools, 0, running = false))
        assertEquals("Running e · 5 tools", TranscriptReducer.summaryLabel(tools, 0, running = true))
        assertEquals("2 notes", TranscriptReducer.summaryLabel(emptyList(), 2, running = false))
        assertEquals("Thinking…", TranscriptReducer.summaryLabel(emptyList(), 1, running = true))
    }

    @Test
    fun lastWorkGroupOfActiveRunIsRunning() {
        val items = reduce(
            listOf(msg("u1", MessageKind.USER, "go"), preview("p1", "cli.read_file")),
            running = true,
            activeRun = "run-1",
        )
        val group = items.last() as TranscriptItem.WorkGroup
        assertTrue(group.isRunning)
        assertEquals("Running read_file", group.summaryLabel)
    }

    // ----------------------------------------------------------- user rows

    @Test
    fun hidesAttachmentsOnlySentinel() {
        val att = AttachmentView(id = "att-1", mimeType = "image/png", filename = "shot.png", sizeBytes = 2048)
        val items = reduce(
            listOf(
                msg("u1", MessageKind.USER, ATTACHMENTS_ONLY_CONTENT, attachments = listOf(att)),
                msg("u2", MessageKind.USER, "caption", attachments = listOf(att)),
                msg("u3", MessageKind.USER, ATTACHMENTS_ONLY_CONTENT),
            ),
        )
        assertEquals(2, items.size)
        val first = items[0] as TranscriptItem.UserBubble
        assertNull(first.text)
        assertEquals(listOf(att), first.attachments)
        assertEquals("caption", (items[1] as TranscriptItem.UserBubble).text)
    }

    @Test
    fun steerMarksAndNoticesAreAttached() {
        val notice = SteerNoticeView(steerId = "s1", text = "use the other branch")
        val items = reduce(
            listOf(
                msg("u1", MessageKind.USER, "steer me"),
                msg("a1", MessageKind.ASSISTANT, "ok", notices = listOf(notice)),
            ),
            marks = listOf(TimelineSteerMark("u1", SteerAnnotation("s1", "pending", waitingToBeRead = true))),
        )
        val bubble = items[0] as TranscriptItem.UserBubble
        assertTrue(bubble.steerAnnotation!!.waitingToBeRead)
        val sys = items[2] as TranscriptItem.SystemNotice
        assertEquals(NoticeTone.WARNING, sys.tone)
        assertTrue(sys.text.contains("use the other branch"))
    }

    @Test
    fun systemRowsBecomeNoticesAndSupersededRowsVanish() {
        val items = reduce(
            listOf(
                msg("s1", MessageKind.SYSTEM, "Context compacted"),
                msg("a1", MessageKind.ASSISTANT, "old", status = MessageStatus.SUPERSEDED),
                msg("x1", MessageKind.OTHER, "mystery"),
                msg("r1", MessageKind.TOOL_RESULT_REFERENCE, "ref"),
            ),
        )
        assertEquals(1, items.size)
        assertEquals("Context compacted", (items.single() as TranscriptItem.SystemNotice).text)
    }

    @Test
    fun duplicateMessageIdsKeepTheLatestVersion() {
        val first = msg("a1", MessageKind.ASSISTANT, "draft", status = MessageStatus.DRAFT)
        val second = first.copy(content = "final", status = MessageStatus.FINALIZED)
        val merged = TranscriptReducer.mergeMessages(listOf(first), listOf(second))
        assertEquals(1, merged.size)
        val item = reduce(merged).single() as TranscriptItem.AssistantMessage
        assertEquals("final", item.rawText)
        assertFalse(item.isStreaming)
    }

    // ----------------------------------------------------------- subagents

    private fun task(id: String, run: String?, status: TaskStatus = TaskStatus.RUNNING, created: Long = 1L) = TaskView(
        taskId = id,
        title = "Task $id",
        status = status,
        runtime = "claude-cli",
        model = "claude-opus-5-5",
        parentThreadId = "th",
        childThreadId = "child-$id",
        createdAt = created,
        parentRunId = run,
        progress = TaskProgress(lastTool = "Edit(x.kt)", latestOutput = "working", running = true),
    )

    @Test
    fun subagentCardsAreInjectedBesideTheirParentRun() {
        val items = reduce(
            listOf(
                msg("u1", MessageKind.USER, "delegate", run = "run-1"),
                preview("p1", "t3_delegate", run = "run-1"),
                msg("a1", MessageKind.ASSISTANT, "Delegated two workers.", run = "run-1"),
                msg("u2", MessageKind.USER, "thanks", run = "run-2"),
            ),
            tasks = listOf(task("b", "run-1", created = 2), task("a", "run-1", created = 1), task("orphan", null)),
        )
        assertEquals(
            listOf("u1", "work:p1", "task:a", "task:b", "a1", "u2", "task:orphan"),
            items.map { it.id },
        )
        val card = items[2] as TranscriptItem.SubagentCard
        assertEquals("claude-opus-5-5", card.task.engineLabel)
    }

    @Test
    fun unmatchedFinishedTaskWaitsForOlderHistoryButLiveOneShows() {
        val tasks = listOf(task("old", "run-0", TaskStatus.COMPLETED), task("live", "run-0", TaskStatus.RUNNING))
        val withOlder = reduce(listOf(msg("u1", MessageKind.USER, "hi")), tasks = tasks, hasOlder = true)
        assertEquals(listOf("u1", "task:live"), withOlder.map { it.id })
        val allLoaded = reduce(listOf(msg("u1", MessageKind.USER, "hi")), tasks = tasks, hasOlder = false)
        assertEquals(listOf("u1", "task:old", "task:live"), allLoaded.map { it.id })
    }

    // ----------------------------------------------------------- live SSE

    @Test
    fun streamingDeltasBuildALiveDraftThenFinalReplyReplacesIt() {
        var live = LiveTurnState()
        live = TranscriptReducer.applyFrame(live, frame("running") { it.copy(progress = ProgressUpdateView("run-1", delta = "Hello ")) })
        live = TranscriptReducer.applyFrame(live, frame("running") { it.copy(progress = ProgressUpdateView("run-1", delta = "**world**")) })
        assertEquals("run-1", live.turnRunId)
        assertEquals("Hello **world**", live.draftText)

        val base = listOf(msg("u1", MessageKind.USER, "hi"))
        val streaming = reduce(base, live = live, running = true, activeRun = "run-1")
        val draft = streaming.last() as TranscriptItem.AssistantMessage
        assertEquals("live:run-1", draft.id)
        assertTrue(draft.isStreaming)

        live = TranscriptReducer.applyFrame(live, frame("final_reply") { it.copy(finalReply = FinalReplyView("run-1", "Hello **world**!")) })
        assertEquals("", live.draftText)
        assertFalse(live.isActive)
        val finished = reduce(base, live = live).last() as TranscriptItem.AssistantMessage
        assertFalse(finished.isStreaming)
        assertEquals("Hello **world**!", finished.rawText)

        // Durable row lands: the live copy is reconciled away, no duplicates.
        val durable = base + msg("a1", MessageKind.ASSISTANT, "Hello **world**!")
        val reconciled = reduce(durable, live = live)
        assertEquals(listOf("u1", "a1"), reconciled.map { it.id })
        assertNull(TranscriptReducer.reconcile(live, durable).finalReply)
    }

    @Test
    fun fullTextProgressReplacesDraftAndNewRunResets() {
        var live = LiveTurnState(turnRunId = "run-1", draftText = "old")
        live = TranscriptReducer.applyFrame(live, frame("running") { it.copy(progress = ProgressUpdateView("run-1", text = "fresh")) })
        assertEquals("fresh", live.draftText)
        live = TranscriptReducer.applyFrame(live, frame("running") { it.copy(progress = ProgressUpdateView("run-2", delta = "x")) })
        assertEquals("run-2", live.turnRunId)
        assertEquals("x", live.draftText)
    }

    @Test
    fun liveDraftUpdatesTimelineDraftRowInPlace() {
        val live = LiveTurnState(turnRunId = "run-1", draftText = "partial answer that grew")
        val items = reduce(
            listOf(msg("a1", MessageKind.ASSISTANT, "partial", status = MessageStatus.DRAFT)),
            live = live,
        )
        val only = items.single() as TranscriptItem.AssistantMessage
        assertEquals("a1", only.id)
        assertEquals("partial answer that grew", only.rawText)
        assertTrue(only.isStreaming)
    }

    @Test
    fun capabilityActivityMergesIntoTailWorkGroupAndReconciles() {
        var live = LiveTurnState()
        live = TranscriptReducer.applyFrame(
            live,
            frame("capability_activity") {
                it.copy(activity = CapabilityActivityView("run-1", "inv-2", "cli.edit_file", "running", inputSummary = "a.kt"))
            },
        )
        val timeline = listOf(msg("u1", MessageKind.USER, "go"), preview("p1", "cli.read_file", invocation = "inv-1"))
        val items = reduce(timeline, live = live, running = true, activeRun = "run-1")
        val group = items.last() as TranscriptItem.WorkGroup
        assertEquals("work:p1", group.id)
        assertEquals(listOf("read_file", "edit_file"), group.toolActivities.map { it.displayName })
        assertTrue(group.isRunning)
        assertEquals("Running edit_file · 2 tools", group.summaryLabel)

        // Durable preview for inv-2 arrives: no duplicate tool.
        val later = timeline + preview("p2", "cli.edit_file", invocation = "inv-2")
        val after = reduce(later, live = live, running = false)
        val g2 = after.last() as TranscriptItem.WorkGroup
        assertEquals(2, g2.toolActivities.size)
        assertEquals(ToolStatus.DONE, g2.toolActivities.last().status)
        assertTrue(TranscriptReducer.reconcile(live, later).activities.isEmpty())
    }

    @Test
    fun gateFrameSetsGateAndFinalReplyClearsIt() {
        var live = LiveTurnState()
        live = TranscriptReducer.applyFrame(
            live,
            frame("gate") { it.copy(gate = GatePromptView("run-1", "g1", "Run shell?", capabilityId = "cli.bash", allowAlways = true)) },
        )
        assertEquals("g1", live.gate?.gateRef)
        assertTrue(live.isActive)
        live = TranscriptReducer.applyFrame(live, frame("final_reply") { it.copy(finalReply = FinalReplyView("run-1", "done")) })
        assertNull(live.gate)
    }

    @Test
    fun unknownAndKeepAliveFramesAreIgnored() {
        val live = LiveTurnState(turnRunId = "run-1", draftText = "x")
        assertSame(live, TranscriptReducer.applyFrame(live, frame("keep_alive")))
        assertSame(live, TranscriptReducer.applyFrame(live, frame("brand_new_event", """{"foo":[1,2,{"bar":null}]}""")))
        // Frames whose typed payload failed to decode don't crash either.
        assertSame(live, TranscriptReducer.applyFrame(live, frame("running")))
        assertSame(live, TranscriptReducer.applyFrame(live, frame("capability_display_preview", """{"preview":"oops"}""")))
    }

    @Test
    fun failedAndCancelledFramesProduceTerminalNotice() {
        var live = LiveTurnState(turnRunId = "run-1", activities = listOf(ToolActivity("k", "bash", status = ToolStatus.RUNNING)))
        live = TranscriptReducer.applyFrame(live, frame("failed", """{"run_state":{"failure_summary":"Model quota exhausted"}}"""))
        assertEquals(RunTerminal.FAILED, live.terminal)
        assertEquals(ToolStatus.FAILED, live.activities.single().status)
        val notice = reduce(emptyList(), live = live).last() as TranscriptItem.SystemNotice
        assertEquals("Run failed: Model quota exhausted", notice.text)
        assertEquals(NoticeTone.ERROR, notice.tone)
    }

    @Test
    fun acceptedStartedAckOpensNewLiveRun() {
        val live = TranscriptReducer.applyFrame(
            LiveTurnState(turnRunId = "run-0", draftText = "old"),
            frame("accepted") { it.copy(ack = SubmitAck(runId = "run-9", delivery = SubmitDelivery.STARTED)) },
        )
        assertEquals("run-9", live.turnRunId)
        assertEquals("", live.draftText)
        assertEquals(1, live.refreshHint)
    }

    @Test
    fun projectionFramesCarryGatesNarrationAndDraft() {
        val json = """
            {"state":{"thread_id":"th","items":[
              {"text":{"id":"t1","run_id":"run-3","body":"Let me check.","narration":true}},
              {"text":{"id":"t2","run_id":"run-3","body":"Partial answer"}},
              {"gate":{"run_id":"run-3","gate_kind":"approval","gate_ref":"g7","headline":"Allow edit?","body":"Edits a.kt","allow_always":true}}
            ]}}
        """.trimIndent()
        var live = TranscriptReducer.applyFrame(LiveTurnState(), frame("projection_update", json))
        assertEquals("run-3", live.turnRunId)
        assertEquals("Partial answer", live.draftText)
        assertEquals(listOf("Let me check."), live.commentary.map { it.text })
        assertEquals("Allow edit?", live.gate?.title)
        assertEquals("approval", live.gate?.gateKind)
        assertTrue(live.gate!!.allowAlways)

        val closed = """{"state":{"thread_id":"th","items":[{"type":"gate","run_id":"run-3","gate_ref":"g7","headline":"x","closed":true}]}}"""
        live = TranscriptReducer.applyFrame(live, frame("projection_update", closed))
        assertNull(live.gate)

        val items = reduce(emptyList(), live = live, running = true, activeRun = "run-3")
        val group = items.first() as TranscriptItem.WorkGroup
        assertEquals(listOf("Let me check."), group.commentaryTexts)
        assertEquals("Partial answer", (items.last() as TranscriptItem.AssistantMessage).rawText)
    }

    @Test
    fun markdownCacheOnlyReparsesTrailingChunkWhileStreaming() {
        val cache = MarkdownBlockCache()
        val base = listOf(msg("u1", MessageKind.USER, "hi"))
        var live = LiveTurnState(turnRunId = "run-1")
        val text = "# Title\n\nFirst paragraph.\n\nSecond para"
        live = live.copy(draftText = text)
        reduce(base, live = live, cache = cache)
        val afterFirst = cache.parseCount
        live = live.copy(draftText = "$text grows")
        reduce(base, live = live, cache = cache)
        assertEquals(afterFirst + 1, cache.parseCount)
    }

    // ----------------------------------------------------------- polling policy

    @Test
    fun pollModePolicy() {
        val idle = com.zlo.mobile.core.model.QueueDoc()
        val cli = com.zlo.mobile.core.model.QueueDoc(runtime = "claude-cli", running = true)
        val native = com.zlo.mobile.core.model.QueueDoc(runtime = "ironclaw", running = true)
        val live = com.zlo.mobile.core.model.StreamStatus.LIVE
        val fallback = com.zlo.mobile.core.model.StreamStatus.POLLING_FALLBACK
        assertEquals(PollMode.FULL, pollModeFor(true, cli, live, emptyList()))
        assertEquals(PollMode.NONE, pollModeFor(false, cli, live, emptyList()))
        assertEquals(PollMode.NONE, pollModeFor(true, native, live, emptyList()))
        assertEquals(PollMode.FULL, pollModeFor(true, native, fallback, emptyList()))
        assertEquals(PollMode.NONE, pollModeFor(true, idle, fallback, emptyList()))
        assertEquals(PollMode.TASKS_ONLY, pollModeFor(true, idle, live, listOf(task("t", null))))
    }
}
