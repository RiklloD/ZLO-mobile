package com.zlo.mobile.feature.inbox.state

import com.zlo.mobile.core.model.FakeZloRepository
import com.zlo.mobile.core.model.InboxAction
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.ZloRepository
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThreadActionsControllerTest {

    /** Records what reaches the computer; [gate] holds a call open, [fail] makes it fail. */
    private class Recorder(private val fake: FakeZloRepository = FakeZloRepository()) : ZloRepository by fake {
        val sent = mutableListOf<Pair<String, InboxAction>>()
        var gate: CompletableDeferred<Unit>? = null
        var fail = false

        override suspend fun mutateInbox(threadId: String, action: InboxAction, until: Long?): Result<InboxListResponse> {
            sent += threadId to action
            gate?.await()
            return if (fail) Result.failure(IllegalStateException("offline")) else fake.mutateInbox(threadId, action, until)
        }
    }

    private fun Recorder.row(id: String) = inboxState.value.rows.first { it.threadId == id }

    private fun Recorder.inboxIds(c: ThreadActionsController) =
        InboxOrganizer.organize(inboxState.value, patches = c.patches.value).let { s -> (s.pinned + s.inbox).map { it.threadId } }

    @Test
    fun `settle moves the row at once, sends settle, and undo sends unsettle`() = runTest(UnconfinedTestDispatcher()) {
        val repo = Recorder()
        val controller = ThreadActionsController(backgroundScope, repo)
        repo.gate = CompletableDeferred()

        controller.perform(repo.row("th-pinned-release"), ThreadAction.Settle)
        // Gone from the inbox before the computer answers, and already on its way there.
        assertTrue("th-pinned-release" !in repo.inboxIds(controller))
        assertEquals(listOf("th-pinned-release" to InboxAction.SETTLE), repo.sent)

        repo.gate!!.complete(Unit)
        assertEquals(InboxState.SETTLED, repo.row("th-pinned-release").state)
        assertTrue(controller.patches.value.isEmpty())

        // The row was pinned: undo still sends unsettle (the pin outlives a settle on the server).
        val undo = controller.messages.first().undo!!
        assertEquals(ThreadAction.Unsettle, undo.action)
        repo.gate = null
        controller.undo(undo, repo.row("th-pinned-release"))
        assertEquals(InboxAction.UNSETTLE, repo.sent.last().second)
        assertEquals(InboxState.PINNED, repo.row("th-pinned-release").state)
    }

    @Test
    fun `a failed settle puts the row back and says so`() = runTest(UnconfinedTestDispatcher()) {
        val repo = Recorder().apply { fail = true }
        val controller = ThreadActionsController(backgroundScope, repo)

        controller.perform(repo.row("th-thesis-draft"), ThreadAction.Settle)

        assertTrue(controller.patches.value.isEmpty())
        assertTrue("th-thesis-draft" in repo.inboxIds(controller))
        val message = controller.messages.first()
        assertTrue(message.isError)
        assertTrue(message.text, "put back" in message.text && "offline" in message.text)
        assertNull(message.undo)
    }

    @Test
    fun `pin, unpin, wake and unsettle each send their own action`() = runTest(UnconfinedTestDispatcher()) {
        val repo = Recorder()
        val controller = ThreadActionsController(backgroundScope, repo)
        controller.perform(repo.row("th-thesis-draft"), ThreadAction.Pin)
        controller.perform(repo.row("th-thesis-draft"), ThreadAction.Unpin)
        controller.perform(repo.row("th-snoozed-costs"), ThreadAction.Wake)
        controller.perform(repo.row("th-settled-old"), ThreadAction.Unsettle)
        assertEquals(
            listOf(InboxAction.PIN, InboxAction.UNPIN, InboxAction.WAKE, InboxAction.UNSETTLE),
            repo.sent.map { it.second },
        )
        assertEquals(InboxState.INBOX, repo.row("th-snoozed-costs").state)
        assertEquals(InboxState.INBOX, repo.row("th-settled-old").state)
    }

    @Test
    fun `a settle still reaches the computer when its screen goes away`() = runTest(UnconfinedTestDispatcher()) {
        val repo = Recorder()
        val screen = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())
        val controller = ThreadActionsController(screen, repo)
        repo.gate = CompletableDeferred()

        controller.perform(repo.row("th-thesis-draft"), ThreadAction.Settle)
        screen.cancel()
        repo.gate!!.complete(Unit)

        assertEquals(InboxState.SETTLED, repo.row("th-thesis-draft").state)
    }
}
