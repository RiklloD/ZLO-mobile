package com.zlo.mobile.feature.thread

import com.zlo.mobile.core.model.AttachmentView
import com.zlo.mobile.core.model.FinalReplyView
import com.zlo.mobile.core.model.GatePromptView
import com.zlo.mobile.core.model.SteerAnnotation
import com.zlo.mobile.core.model.SteerNoticeView
import com.zlo.mobile.core.model.TaskView
import com.zlo.mobile.feature.thread.markdown.MarkdownBlock

enum class ToolStatus { RUNNING, DONE, FAILED }

data class ToolActivity(
    /** Invocation id when known, else the source row / frame id. */
    val key: String,
    val capabilityId: String,
    val inputSummary: String? = null,
    val outputPreview: String? = null,
    val summary: String? = null,
    val status: ToolStatus = ToolStatus.DONE,
    val invocationId: String? = null,
) {
    /** `cli.read_file` → `read_file`, `mcp__srv__search` → `search`. */
    val displayName: String
        get() = shortToolName(capabilityId)
}

fun shortToolName(capabilityId: String): String {
    val raw = capabilityId.trim().ifEmpty { return "tool" }
    val afterDouble = if (raw.contains("__")) raw.substringAfterLast("__") else raw
    return afterDouble.substringAfterLast('.').substringAfterLast('/').ifEmpty { raw }
}

sealed interface TranscriptItem {
    /** Stable LazyColumn key. */
    val id: String

    /** The run the item belongs to, used to anchor subagent cards. */
    val turnRunId: String?

    data class UserBubble(
        override val id: String,
        /** Null when the row is attachments-only (sentinel content hidden). */
        val text: String?,
        val attachments: List<AttachmentView> = emptyList(),
        val steerAnnotation: SteerAnnotation? = null,
        val steerNotices: List<SteerNoticeView> = emptyList(),
        val timestamp: String? = null,
        override val turnRunId: String? = null,
    ) : TranscriptItem

    data class AssistantMessage(
        override val id: String,
        val markdownBlocks: List<MarkdownBlock>,
        val isStreaming: Boolean,
        val timestamp: String? = null,
        override val turnRunId: String? = null,
        /** Raw text, for copy-to-clipboard. */
        val rawText: String = "",
    ) : TranscriptItem

    data class WorkGroup(
        override val id: String,
        override val turnRunId: String?,
        val commentaryTexts: List<String>,
        val toolActivities: List<ToolActivity>,
        val isRunning: Boolean,
        val summaryLabel: String,
    ) : TranscriptItem

    data class SubagentCard(val task: TaskView) : TranscriptItem {
        override val id: String get() = "task:${task.taskId}"
        override val turnRunId: String? get() = task.parentRunId
    }

    data class SystemNotice(
        override val id: String,
        val text: String,
        val tone: NoticeTone = NoticeTone.NEUTRAL,
        override val turnRunId: String? = null,
    ) : TranscriptItem
}

enum class NoticeTone { NEUTRAL, WARNING, ERROR }

enum class RunTerminal { CANCELLED, FAILED }

data class LiveText(val id: String, val text: String)

/**
 * Everything the live SSE stream told us about the in-flight run that the
 * durable timeline may not have caught up with yet.
 */
data class LiveTurnState(
    val turnRunId: String? = null,
    val draftText: String = "",
    /** Narration text the run moved past (projection `narration`). */
    val commentary: List<LiveText> = emptyList(),
    val progressSummary: String? = null,
    val activities: List<ToolActivity> = emptyList(),
    val finalReply: FinalReplyView? = null,
    val gate: GatePromptView? = null,
    val terminal: RunTerminal? = null,
    val terminalMessage: String? = null,
    /** Bumped when a frame implies the durable state moved (refetch hint). */
    val refreshHint: Int = 0,
) {
    val isActive: Boolean
        get() = turnRunId != null && finalReply == null && terminal == null

    val isEmpty: Boolean
        get() = draftText.isEmpty() && commentary.isEmpty() && activities.isEmpty() &&
            finalReply == null && gate == null && terminal == null
}
