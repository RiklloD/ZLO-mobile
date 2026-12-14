package com.zlo.mobile.feature.notify

import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxProfile
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.InboxStatus
import com.zlo.mobile.core.model.MonitorPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDiffEngineTest {
    private val prefs = MonitorPreferences(backgroundMonitorEnabled = true)

    private fun snapshot(vararg rows: Pair<String, InboxStatus?>, snoozed: Set<String> = emptySet()) =
        InboxListResponse(
            rows = rows.map { (id, status) ->
                InboxRow(
                    threadId = id,
                    title = "Thread $id",
                    profileId = "dev",
                    status = status,
                    state = if (id in snoozed) InboxState.SNOOZED else InboxState.INBOX,
                )
            },
            profiles = listOf(InboxProfile(profileId = "dev", displayName = "Dev")),
        )

    private fun diff(prev: InboxListResponse?, next: InboxListResponse, p: MonitorPreferences = prefs) =
        NotificationDiffEngine.diff(prev, next, p)

    @Test
    fun firstSnapshotIsBaselineAndNeverNotifies() {
        val first = snapshot("a" to InboxStatus.NEEDS_INPUT, "b" to InboxStatus.DONE, "c" to InboxStatus.FAILED)
        assertTrue(diff(null, first).isEmpty())
    }

    @Test
    fun transitionIntoNeedsInputEmitsOnce() {
        val s0 = snapshot("a" to InboxStatus.WORKING)
        val s1 = snapshot("a" to InboxStatus.NEEDS_INPUT)
        assertEquals(listOf(NotifyEvent.NeedsInput("a", "Thread a", "Dev")), diff(s0, s1))
    }

    @Test
    fun repeatedRefreshesWhileStillWaitingEmitNothing() {
        val s1 = snapshot("a" to InboxStatus.NEEDS_INPUT)
        val s2 = snapshot("a" to InboxStatus.NEEDS_INPUT, "b" to InboxStatus.WORKING)
        assertTrue(diff(s1, s1).isEmpty())
        assertTrue(diff(s1, s2).isEmpty())
        assertTrue(diff(s2, s2).isEmpty())
    }

    @Test
    fun newRowAlreadyWaitingNotifies() {
        val s0 = snapshot("a" to InboxStatus.WORKING)
        val s1 = snapshot("a" to InboxStatus.WORKING, "child" to InboxStatus.NEEDS_INPUT)
        assertEquals(listOf(NotifyEvent.NeedsInput("child", "Thread child", "Dev")), diff(s0, s1))
    }

    @Test
    fun workingToDoneEmitsDone() {
        assertEquals(
            listOf(NotifyEvent.Done("a", "Thread a", "Dev")),
            diff(snapshot("a" to InboxStatus.WORKING), snapshot("a" to InboxStatus.DONE)),
        )
        assertEquals(
            listOf(NotifyEvent.Done("a", "Thread a", "Dev")),
            diff(snapshot("a" to InboxStatus.BACKGROUND), snapshot("a" to InboxStatus.DONE)),
        )
        assertEquals(
            listOf(NotifyEvent.Done("a", "Thread a", "Dev")),
            diff(snapshot("a" to InboxStatus.NEEDS_INPUT), snapshot("a" to InboxStatus.DONE)),
        )
    }

    @Test
    fun doneFromIdleOrUnknownRowsIsSilent() {
        assertTrue(diff(snapshot("a" to InboxStatus.STOPPED), snapshot("a" to InboxStatus.DONE)).isEmpty())
        assertTrue(diff(snapshot(), snapshot("a" to InboxStatus.DONE)).isEmpty())
    }

    @Test
    fun workingToFailedEmitsFailed() {
        assertEquals(
            listOf(NotifyEvent.Failed("a", "Thread a", "Dev")),
            diff(snapshot("a" to InboxStatus.WORKING), snapshot("a" to InboxStatus.FAILED)),
        )
        assertEquals(
            listOf(NotifyEvent.Failed("a", "Thread a", "Dev")),
            diff(snapshot("a" to InboxStatus.WORKING), snapshot("a" to InboxStatus.INTERRUPTED)),
        )
        // Already failed -> interrupted is not a new failure.
        assertTrue(diff(snapshot("a" to InboxStatus.FAILED), snapshot("a" to InboxStatus.INTERRUPTED)).isEmpty())
    }

    @Test
    fun leavingNeedsInputWithoutFinishingWithdrawsAlert() {
        assertEquals(
            listOf(NotifyEvent.Resolved("a")),
            diff(snapshot("a" to InboxStatus.NEEDS_INPUT), snapshot("a" to InboxStatus.WORKING)),
        )
    }

    @Test
    fun preferenceFlagsSuppressMutedCategories() {
        val muted = prefs.copy(notifyNeedsInput = false, notifyDone = false, notifyFailed = false)
        val before = snapshot("a" to InboxStatus.WORKING, "b" to InboxStatus.WORKING, "c" to InboxStatus.WORKING)
        val after = snapshot("a" to InboxStatus.NEEDS_INPUT, "b" to InboxStatus.DONE, "c" to InboxStatus.FAILED)
        assertTrue(diff(before, after, muted).isEmpty())

        val onlyDone = prefs.copy(notifyNeedsInput = false, notifyFailed = false)
        assertEquals(listOf(NotifyEvent.Done("b", "Thread b", "Dev")), diff(before, after, onlyDone))

        val all = diff(before, after)
        assertEquals(3, all.size)
    }

    @Test
    fun snoozedThreadsNeverAlert() {
        val before = snapshot("a" to InboxStatus.WORKING, snoozed = setOf("a"))
        val after = snapshot("a" to InboxStatus.NEEDS_INPUT, snoozed = setOf("a"))
        assertTrue(diff(before, after).isEmpty())
    }

    @Test
    fun summaryHeadline() {
        val s = snapshot(
            "a" to InboxStatus.WORKING,
            "b" to InboxStatus.BACKGROUND,
            "c" to InboxStatus.NEEDS_INPUT,
            "d" to InboxStatus.DONE,
        )
        assertEquals("ZLO Monitor · 2 running, 1 needs you", NotificationDiffEngine.summarize(s).headline)
        assertEquals("ZLO Monitor · Connected", NotificationDiffEngine.summarize(snapshot()).headline)
    }
}
