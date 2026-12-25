package com.zlo.mobile.feature.inbox.domain

import com.zlo.mobile.core.model.ATTACHMENTS_ONLY_CONTENT
import com.zlo.mobile.core.model.FakeZloRepository
import com.zlo.mobile.core.model.MissionMap
import com.zlo.mobile.core.model.MissionStartRequest
import com.zlo.mobile.core.model.MissionStartResponse
import com.zlo.mobile.core.model.NewThreadDraft
import com.zlo.mobile.core.model.ProductInboundAttachment
import com.zlo.mobile.core.model.ProfileThreadCreateResponse
import com.zlo.mobile.core.model.SubmitAck
import com.zlo.mobile.core.model.ThreadGoalResponse
import com.zlo.mobile.core.model.ThreadGoalSetRequest
import com.zlo.mobile.core.model.ThreadRouteResponse
import com.zlo.mobile.core.model.WorktreeResponse
import com.zlo.mobile.core.model.ZloRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Wraps the shared fake, counting calls and failing chosen steps a set number of times. */
private class FlakyRepository(val inner: FakeZloRepository = FakeZloRepository()) : ZloRepository by inner {
    var failCreate = 0
    var failRoute = 0
    var failWorktree = 0
    var failGoal = 0
    var failSend = 0

    val createCalls = mutableListOf<Pair<String, String>>()
    val routeCalls = mutableListOf<String>()
    val worktreeCalls = mutableListOf<String>()
    val goalCalls = mutableListOf<ThreadGoalSetRequest>()
    val sendCalls = mutableListOf<Triple<String, String, String>>()
    val sendAttachments = mutableListOf<List<ProductInboundAttachment>>()

    override suspend fun createProfileThread(profileId: String, clientActionId: String): Result<ProfileThreadCreateResponse> {
        createCalls += profileId to clientActionId
        if (failCreate-- > 0) return Result.failure(IOException("create timed out"))
        return inner.createProfileThread(profileId, clientActionId)
    }

    override suspend fun setThreadRoute(threadId: String, provider: String?, model: String?, effort: String?): Result<ThreadRouteResponse> {
        routeCalls += threadId
        if (failRoute-- > 0) return Result.failure(IOException("route 502"))
        return inner.setThreadRoute(threadId, provider, model, effort)
    }

    override suspend fun createWorktree(threadId: String): Result<WorktreeResponse> {
        worktreeCalls += threadId
        if (failWorktree-- > 0) return Result.failure(IOException("worktree busy"))
        return inner.createWorktree(threadId)
    }

    override suspend fun setThreadGoal(request: ThreadGoalSetRequest): Result<ThreadGoalResponse> {
        goalCalls += request
        if (failGoal-- > 0) return Result.failure(IOException("goal 500"))
        return inner.setThreadGoal(request)
    }

    override suspend fun sendMessage(
        threadId: String,
        content: String,
        attachments: List<ProductInboundAttachment>,
        clientActionId: String,
    ): Result<SubmitAck> {
        sendCalls += Triple(threadId, content, clientActionId)
        sendAttachments += attachments
        if (failSend-- > 0) return Result.failure(IOException("connection reset"))
        return inner.sendMessage(threadId, content, attachments, clientActionId)
    }
}

class NewThreadSagaTest {

    private val repo = FlakyRepository()
    private val drafts = repo.inner // FakeZloRepository is also a DraftStore
    private var ids = 0
    private val saga = NewThreadSaga(repo, drafts) { "action-${++ids}" }

    private val fullDraft = NewThreadDraft(
        profileId = "zlo-mobile",
        prompt = "  Build the inbox  ",
        provider = "claude-cli",
        model = "claude-opus-5-5",
        effort = "high",
        useWorktree = true,
        goalObjective = "All tests green",
        clientActionId = "",
    )

    @Test
    fun `happy path runs every step once and clears the draft`() = runTest {
        val steps = mutableListOf<SagaStep>()
        val result = saga.run(fullDraft, onStep = { steps += it })
        val ok = result as NewThreadSagaResult.Success
        assertEquals(1, repo.createCalls.size)
        assertEquals("zlo-mobile" to "action-1", repo.createCalls.single())
        assertEquals(listOf(ok.threadId), repo.routeCalls)
        assertEquals(listOf(ok.threadId), repo.worktreeCalls)
        assertEquals("All tests green", repo.goalCalls.single().objective)
        assertEquals(Triple(ok.threadId, "Build the inbox", "action-1"), repo.sendCalls.single())
        assertNull(drafts.pendingDraft.value)
        assertEquals(
            listOf(
                SagaStep.SAVE_DRAFT,
                SagaStep.CREATE_THREAD,
                SagaStep.SET_ROUTE,
                SagaStep.CREATE_WORKTREE,
                SagaStep.SET_GOAL,
                SagaStep.SEND_MESSAGE,
                SagaStep.CLEAR_DRAFT,
            ),
            steps,
        )
    }

    @Test
    fun `with Mission Control a plain draft is one start, and the same one when it is sent again`() = runTest {
        val fake = FakeZloRepository(mission = MissionMap(1))
        var fail = true
        val repo = object : ZloRepository by fake {
            override suspend fun startMission(environmentId: String, request: MissionStartRequest): Result<MissionStartResponse> {
                val answer = fake.startMission(environmentId, request)
                return if (fail) Result.failure(IOException("the answer got lost")) else answer
            }
            override suspend fun createProfileThread(profileId: String, clientActionId: String) = error("not step by step")
        }
        val saga = NewThreadSaga(repo, fake) { "action-1" }
        val draft = NewThreadDraft(profileId = "dev", prompt = " Tidy up ", goalObjective = "All tidy")
        val failed = saga.run(draft) as NewThreadSagaResult.Failed
        assertEquals(SagaStep.START_PROJECT, failed.step)
        assertEquals("the draft is kept", " Tidy up ", fake.pendingDraft.value!!.prompt)
        fail = false
        assertEquals("th-started", (saga.run(failed.draft) as NewThreadSagaResult.Success).threadId)
        assertEquals(List(2) { MissionStartRequest("dev", "Tidy up", "All tidy", clientActionId = "action-1") }, fake.missionStarts)
        assertNull(fake.pendingDraft.value)
    }

    @Test
    fun `with Mission Control a chosen model, worktree or file still goes step by step`() = runTest {
        val fake = FakeZloRepository(mission = MissionMap(1))
        val saga = NewThreadSaga(fake, fake) { "action-1" }
        val plain = NewThreadDraft(profileId = "zlo-mobile", prompt = "Go")
        saga.run(plain.copy(model = "claude-opus-5-5"))
        saga.run(plain.copy(useWorktree = true))
        saga.run(plain, listOf(ProductInboundAttachment("image/png", "a.png", "AA==")))
        assertTrue(fake.missionStarts.isEmpty())
    }

    @Test
    fun `send failure then retry reuses thread and clientActionId without a second create`() = runTest {
        repo.failSend = 1
        val first = saga.run(fullDraft)
        first as NewThreadSagaResult.Failed
        assertEquals(SagaStep.SEND_MESSAGE, first.step)
        assertEquals("connection reset", first.message)
        val threadId = assertNotNull(first.draft.createdThreadId).let { first.draft.createdThreadId!! }

        // The created thread id was persisted before the failing step.
        assertEquals(threadId, drafts.pendingDraft.value?.createdThreadId)
        assertEquals("action-1", drafts.pendingDraft.value?.clientActionId)

        val retry = saga.run(first.draft)
        retry as NewThreadSagaResult.Success
        assertEquals(threadId, retry.threadId)
        assertEquals(1, repo.createCalls.size)
        // Route / worktree / goal already succeeded: not repeated.
        assertEquals(1, repo.routeCalls.size)
        assertEquals(1, repo.worktreeCalls.size)
        assertEquals(1, repo.goalCalls.size)
        // Both send attempts carry the same idempotency key and thread.
        assertEquals(2, repo.sendCalls.size)
        assertTrue(repo.sendCalls.all { it.first == threadId && it.third == "action-1" })
        assertNull(drafts.pendingDraft.value)
    }

    @Test
    fun `step 3 failure (route) then retry continues the same thread`() = runTest {
        repo.failRoute = 1
        val first = saga.run(fullDraft) as NewThreadSagaResult.Failed
        assertEquals(SagaStep.SET_ROUTE, first.step)
        val threadId = first.draft.createdThreadId!!
        assertTrue(repo.worktreeCalls.isEmpty())
        assertTrue(repo.sendCalls.isEmpty())

        val retry = saga.run(first.draft) as NewThreadSagaResult.Success
        assertEquals(threadId, retry.threadId)
        assertEquals(1, repo.createCalls.size)
        assertEquals(listOf(threadId, threadId), repo.routeCalls)
        assertEquals(1, repo.sendCalls.size)
    }

    @Test
    fun `goal failure after worktree does not create a second worktree on retry`() = runTest {
        repo.failGoal = 1
        val first = saga.run(fullDraft) as NewThreadSagaResult.Failed
        assertEquals(SagaStep.SET_GOAL, first.step)
        val threadId = first.draft.createdThreadId!!
        assertEquals(setOf(SagaStep.SET_ROUTE, SagaStep.CREATE_WORKTREE), saga.completedSteps(threadId))

        saga.run(first.draft) as NewThreadSagaResult.Success
        assertEquals(1, repo.createCalls.size)
        assertEquals(1, repo.worktreeCalls.size)
        assertEquals(2, repo.goalCalls.size)
    }

    @Test
    fun `create failure then retry sends the same clientActionId so the server can dedupe`() = runTest {
        repo.failCreate = 1
        val first = saga.run(fullDraft) as NewThreadSagaResult.Failed
        assertEquals(SagaStep.CREATE_THREAD, first.step)
        assertNull(first.draft.createdThreadId)

        saga.run(first.draft) as NewThreadSagaResult.Success
        assertEquals(listOf("action-1", "action-1"), repo.createCalls.map { it.second })
        assertEquals(1, ids)
    }

    @Test
    fun `after process death a fresh saga resumes from the persisted draft without re-creating`() = runTest {
        repo.failSend = 1
        saga.run(fullDraft) as NewThreadSagaResult.Failed
        val persisted = drafts.pendingDraft.value!!

        val revived = NewThreadSaga(repo, drafts) { error("must reuse the persisted clientActionId") }
        val result = revived.run(persisted) as NewThreadSagaResult.Success
        assertEquals(persisted.createdThreadId, result.threadId)
        assertEquals(1, repo.createCalls.size)
        assertEquals(listOf("action-1", "action-1"), repo.sendCalls.map { it.third })
    }

    @Test
    fun `no route, worktree or goal calls when not requested, and blank prompt skips send`() = runTest {
        val result = saga.run(NewThreadDraft(profileId = "thesis", prompt = "   ")) as NewThreadSagaResult.Success
        assertNotNull(result.threadId)
        assertTrue(repo.routeCalls.isEmpty())
        assertTrue(repo.worktreeCalls.isEmpty())
        assertTrue(repo.goalCalls.isEmpty())
        assertTrue(repo.sendCalls.isEmpty())
    }

    @Test
    fun `attachments-only message uses the attachments-only sentinel`() = runTest {
        val att = ProductInboundAttachment(mimeType = "image/png", filename = "shot.png", dataBase64 = "iVBOR")
        saga.run(NewThreadDraft(profileId = "thesis", prompt = ""), listOf(att)) as NewThreadSagaResult.Success
        assertEquals(ATTACHMENTS_ONLY_CONTENT, repo.sendCalls.single().second)
        assertEquals(listOf(att), repo.sendAttachments.single())
    }

    @Test
    fun `failed worktree response is treated as a failure`() = runTest {
        val wtRepo = object : ZloRepository by repo {
            override suspend fun createWorktree(threadId: String) =
                Result.success(WorktreeResponse(ok = false, message = "not a git repo"))
        }
        val s = NewThreadSaga(wtRepo, drafts) { "wt-action" }
        val result = s.run(NewThreadDraft(profileId = "thesis", prompt = "hi", useWorktree = true)) as NewThreadSagaResult.Failed
        assertEquals(SagaStep.CREATE_WORKTREE, result.step)
        assertEquals("not a git repo", result.message)
        assertTrue(repo.sendCalls.isEmpty())
        assertNotNull(drafts.pendingDraft.value?.createdThreadId)
    }
}
