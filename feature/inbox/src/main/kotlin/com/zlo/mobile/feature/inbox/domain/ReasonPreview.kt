package com.zlo.mobile.feature.inbox.domain

import com.zlo.mobile.core.model.MessageKind
import com.zlo.mobile.core.model.MessageStatus
import com.zlo.mobile.core.model.TaskView
import com.zlo.mobile.core.model.TimelineMessage

/** Turns a thread's latest activity into a one-line "why it needs you" preview. */
object ReasonPreview {

    const val MAX_LENGTH = 160

    private val MARKDOWN_PREFIX = Regex("^\\s*(#{1,6}\\s+|[-*+]\\s+|>\\s*|\\d+\\.\\s+)")
    private val INLINE_MARKDOWN = Regex("[*_`]+")
    private val LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val SPACES = Regex("\\s+")

    /**
     * Uses the newest final assistant message (not commentary). A question line is
     * preferred, since that's usually what the agent is waiting on; otherwise the
     * last line of prose. Code blocks are skipped.
     */
    fun fromTimeline(messages: List<TimelineMessage>, preferQuestion: Boolean = true): String? {
        val msg = messages
            .asReversed()
            .firstOrNull {
                it.kind == MessageKind.ASSISTANT &&
                    !it.commentary &&
                    it.status != MessageStatus.SUPERSEDED &&
                    !it.content.isNullOrBlank()
            } ?: return null
        val lines = proseLines(msg.content.orEmpty())
        if (lines.isEmpty()) return null
        val pick = if (preferQuestion) lines.lastOrNull { it.endsWith("?") } ?: lines.last() else lines.last()
        return truncate(pick)
    }

    /** Fallback from subagent tasks: latest output of a live task, else a summary. */
    fun fromTasks(tasks: List<TaskView>): String? {
        val live = tasks.filter { it.status.isLive }
        val text = live.firstNotNullOfOrNull { it.progress?.latestOutput?.takeIf(String::isNotBlank) }
            ?: live.firstNotNullOfOrNull { it.summary?.takeIf(String::isNotBlank) }
            ?: return null
        return proseLines(text).lastOrNull()?.let(::truncate)
    }

    /** The first thing a result written as Markdown says in plain words. */
    fun firstProse(content: String): String? = proseLines(content).firstOrNull()?.let(::truncate)

    private fun proseLines(content: String): List<String> {
        val out = ArrayList<String>()
        var inFence = false
        for (raw in content.lineSequence()) {
            if (raw.trimStart().startsWith("```")) {
                inFence = !inFence
                continue
            }
            if (inFence) continue
            val cleaned = raw
                .replace(LINK, "$1")
                .replace(MARKDOWN_PREFIX, "")
                .replace(INLINE_MARKDOWN, "")
                .replace(SPACES, " ")
                .trim()
            if (cleaned.isNotEmpty()) out += cleaned
        }
        return out
    }

    private fun truncate(s: String): String =
        if (s.length <= MAX_LENGTH) s else s.take(MAX_LENGTH - 1).trimEnd() + "…"
}
