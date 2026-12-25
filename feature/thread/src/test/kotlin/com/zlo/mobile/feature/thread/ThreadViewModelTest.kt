package com.zlo.mobile.feature.thread

import androidx.lifecycle.viewModelScope
import com.zlo.mobile.core.model.FakeZloRepository
import com.zlo.mobile.core.model.InboxAction
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.QueueDoc
import com.zlo.mobile.core.model.TimelinePage
import com.zlo.mobile.core.model.ZloRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThreadViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private class CountingRepo(
        private val fake: FakeZloRepository = FakeZloRepository(),
        var queue: QueueDoc? = null,
    ) : ZloRepository by fake {
        var timelineFetches = 0
        var queueFetches = 0
        val inboxActions = mutableListOf<Pair<String, InboxAction>>()

        override suspend fun fetchTimeline(threadId: String, limit: Int, cursor: String?): Result<TimelinePage> {
            timelineFetches++
            return fake.fetchTimeline(threadId, limit, cursor)
        }

        override suspend fun getThreadQueue(threadId: String): Result<QueueDoc> {
            queueFetches++
            return queue?.let { Result.success(it) } ?: fake.getThreadQueue(threadId)
        }

        override suspend fun mutateInbox(threadId: String, action: InboxAction, until: Long?): Result<InboxListResponse> {
            inboxActions += threadId to action
            return fake.mutateInbox(threadId, action, until)
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        TimelineMemory.clear()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun visitsOnEnterAndPollsCliRunOnlyWhileForegrounded() = runTest(dispatcher) {
        // FakeZloRepository's th-main-build runs on "antigravity" (a CLI provider) → external run.
        val repo = CountingRepo()
        val vm = ThreadViewModel(repo, "th-main-build")
        runCurrent()
        assertEquals(listOf("th-main-build" to InboxAction.VISIT), repo.inboxActions)
        assertEquals(1, repo.timelineFetches)

        // Not foregrounded yet: no polling.
        advanceTimeBy(6_000)
        assertEquals(1, repo.timelineFetches)

        vm.onForeground()
        runCurrent()
        advanceTimeBy(CLI_POLL_INTERVAL_MS + 10)
        assertEquals(2, repo.timelineFetches)
        advanceTimeBy(CLI_POLL_INTERVAL_MS)
        assertEquals(3, repo.timelineFetches)
        assertTrue(repo.queueFetches >= 3)

        // Leaving the screen stops polling immediately.
        vm.onBackground()
        runCurrent()
        advanceTimeBy(20_000)
        assertEquals(3, repo.timelineFetches)
        vm.viewModelScope.cancel()
    }

    @Test
    fun queuedCommandNeverExecutesImmediatelyIfCatalogArrivedAfterRender() = runTest(dispatcher) {
        val vm = ThreadViewModel(CountingRepo(), "th-main-build")
        runCurrent()
        vm.updateComposer("/goal check startup")
        runCurrent()
        assertTrue(vm.uiState.value.isCommand)
        val before = vm.uiState.value.queuedCount
        vm.send(SendMode.QUEUE)
        runCurrent()
        assertEquals(before + 1, vm.uiState.value.queuedCount)
        assertEquals("/goal check startup", vm.uiState.value.data.queue.items.last().text)
        vm.viewModelScope.cancel()
    }

    @Test
    fun idleNativeThreadDoesNotPoll() = runTest(dispatcher) {
        val repo = CountingRepo(queue = QueueDoc(threadId = "th-main-build", runtime = "ironclaw", running = false))
        val vm = ThreadViewModel(repo, "th-main-build")
        runCurrent()
        vm.onForeground()
        runCurrent()
        advanceTimeBy(15_000)
        assertEquals(1, repo.timelineFetches)
        vm.viewModelScope.cancel()
    }

    @Test
    fun throttleLatestCoalescesBurstsAndKeepsLastValue() = runTest(dispatcher) {
        val source = flow {
            repeat(20) {
                emit(it)
                delay(10)
            }
        }
        val out = mutableListOf<Int>()
        val job = launch { source.throttleLatest(80).toList(out) }
        advanceTimeBy(1_000)
        job.join()
        assertEquals(0, out.first())
        assertEquals(19, out.last())
        assertTrue("expected coalescing, got ${out.size} emissions", out.size <= 4)
    }

    /** One slow read (here the goal) must not hold the transcript back. */
    @Test
    fun transcriptPaintsBeforeSlowReadsAnswer() = runTest(dispatcher) {
        val fake = FakeZloRepository()
        val repo = object : ZloRepository by fake {
            override suspend fun getThreadGoal(threadId: String) =
                fake.getThreadGoal(threadId).also { delay(30_000) }
        }
        val vm = ThreadViewModel(repo, "th-main-build")
        runCurrent()
        val state = vm.uiState.value
        assertTrue("timeline should be on screen", state.data.loaded && state.data.messages.isNotEmpty())
        vm.viewModelScope.cancel()
    }

    /** Reopening a thread shows its last transcript before any read answers. */
    @Test
    fun reopenedThreadPaintsFromMemoryBeforeTheNetwork() = runTest(dispatcher) {
        val first = ThreadViewModel(CountingRepo(), "th-main-build")
        runCurrent()
        val shown = first.uiState.value.data.messages
        assertTrue(shown.isNotEmpty())
        first.viewModelScope.cancel()

        val fake = FakeZloRepository()
        val stalled = object : ZloRepository by fake {
            override suspend fun fetchTimeline(threadId: String, limit: Int, cursor: String?): Result<TimelinePage> {
                delay(30_000)
                return fake.fetchTimeline(threadId, limit, cursor)
            }
        }
        val again = ThreadViewModel(stalled, "th-main-build")
        assertEquals(shown, again.uiState.value.data.messages)
        // The transcript is built on a real background thread, which the test's clock doesn't move.
        val giveUp = System.nanoTime() + 5_000_000_000L
        do {
            runCurrent()
            if (again.uiState.value.transcript.isNotEmpty()) break
            Thread.sleep(5)
        } while (System.nanoTime() < giveUp)
        assertTrue("transcript drawn from memory", again.uiState.value.transcript.isNotEmpty())
        assertTrue(again.uiState.value.data.loaded)
        again.viewModelScope.cancel()
    }
}
