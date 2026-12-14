package com.zlo.mobile.feature.notify

import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.InboxStatus
import com.zlo.mobile.core.model.MonitorPreferences

sealed interface NotifyEvent {
    val threadId: String

    data class NeedsInput(override val threadId: String, val title: String, val profileName: String) : NotifyEvent
    data class Done(override val threadId: String, val title: String, val profileName: String) : NotifyEvent
    data class Failed(override val threadId: String, val title: String, val profileName: String) : NotifyEvent

    /** The thread left NEEDS_INPUT without finishing (answered elsewhere): withdraw its alert. */
    data class Resolved(override val threadId: String) : NotifyEvent
}

/**
 * Pure transition detector between two `/inbox` snapshots.
 *
 * Rules:
 * - The first snapshot (`previous == null`) is a baseline and never notifies.
 * - [NotifyEvent.NeedsInput] only on a transition *into* NEEDS_INPUT (including a brand-new row
 *   that appears already waiting, e.g. a freshly delegated child). Repeats while still waiting emit nothing.
 * - [NotifyEvent.Done] only from WORKING / BACKGROUND / NEEDS_INPUT to DONE.
 * - [NotifyEvent.Failed] on a transition into FAILED or INTERRUPTED from any other known status.
 * - Snoozed threads never alert. Muted categories (per [MonitorPreferences]) are dropped.
 */
object NotificationDiffEngine {
    private val DONE_SOURCES = setOf(InboxStatus.WORKING, InboxStatus.BACKGROUND, InboxStatus.NEEDS_INPUT)
    private val FAILED_STATES = setOf(InboxStatus.FAILED, InboxStatus.INTERRUPTED)

    fun diff(
        previous: InboxListResponse?,
        current: InboxListResponse,
        preferences: MonitorPreferences,
    ): List<NotifyEvent> {
        if (previous == null) return emptyList()
        val before = previous.rows.associateBy { it.threadId }
        val profileNames = current.profiles.associate { it.profileId to it.displayName }
        val events = mutableListOf<NotifyEvent>()

        for (row in current.rows) {
            val old = before[row.threadId]
            val from = old?.status
            val to = row.status
            if (from == to) continue

            if (from == InboxStatus.NEEDS_INPUT && to != InboxStatus.DONE && to !in FAILED_STATES) {
                events += NotifyEvent.Resolved(row.threadId)
                continue
            }
            if (row.state == InboxState.SNOOZED) continue

            val title = row.displayTitle
            val profile = profileNames[row.profileId] ?: row.profileId
            when {
                to == InboxStatus.NEEDS_INPUT -> if (preferences.notifyNeedsInput) {
                    events += NotifyEvent.NeedsInput(row.threadId, title, profile)
                }

                to == InboxStatus.DONE && from in DONE_SOURCES -> if (preferences.notifyDone) {
                    events += NotifyEvent.Done(row.threadId, title, profile)
                }

                to in FAILED_STATES && old != null && from !in FAILED_STATES -> if (preferences.notifyFailed) {
                    events += NotifyEvent.Failed(row.threadId, title, profile)
                }
            }
        }
        return events
    }

    /** Summary counts for the ongoing monitor notification. */
    fun summarize(snapshot: InboxListResponse): MonitorSummary = MonitorSummary(
        running = snapshot.rows.count(InboxRow::isLiveWorking),
        needsInput = snapshot.rows.count(InboxRow::isNeedsInput),
    )
}

data class MonitorSummary(val running: Int, val needsInput: Int) {
    val headline: String
        get() {
            val parts = buildList {
                if (running > 0) add("$running running")
                if (needsInput > 0) add("$needsInput needs you")
            }
            return if (parts.isEmpty()) "ZLO Monitor · Connected" else "ZLO Monitor · ${parts.joinToString(", ")}"
        }
}
