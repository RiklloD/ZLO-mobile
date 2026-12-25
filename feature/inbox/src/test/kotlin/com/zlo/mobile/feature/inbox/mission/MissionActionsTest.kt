package com.zlo.mobile.feature.inbox.mission

import com.zlo.mobile.core.model.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MissionActionsTest {
    private val ask = AttentionItem(AttentionKind.QUESTION, "call", "p", "p", "dev", runId = "run", questionFieldId = "q1",
        choices = listOf(AttentionChoice("a", "Blue")), question = "Which?")
    private val project = MapProject("p", title = "Release")
    private val map = MissionMap(1, listOf(MapProfile("dev", "Dev", projects = listOf(project))), listOf(ask))
    private val rows = List(5) { MissionLedgerRow("s$it", "dev", "Settled $it", settledAt = 100L - it) }

    private class Held(val fake: FakeZloRepository) : ZloRepository by fake {
        var gate: CompletableDeferred<Unit>? = null
        var fail = false
        val sentTo = mutableListOf<String>()
        val ledgerGate = ArrayDeque<CompletableDeferred<Unit>>()

        override suspend fun changeMission(environmentId: String, change: MissionChange): Result<Unit> {
            sentTo += environmentId
            gate?.await()
            if (fail) { fake.missionChanges += change; return Result.failure(IllegalStateException("offline")) }
            return fake.changeMission(environmentId, change)
        }

        override suspend fun missionLedger(environmentId: String, profileId: String?, query: String?, cursor: String?, limit: Int): Result<MissionLedgerPage> {
            ledgerGate.removeFirstOrNull()?.await()
            return fake.missionLedger(environmentId, profileId, query, cursor, 2)
        }
    }

    private fun held() = Held(FakeZloRepository(mission = map, ledger = rows))

    @Test
    fun `an answer is out of sight at once, and two presses are one`() = runTest(UnconfinedTestDispatcher()) {
        val repo = held().apply { gate = CompletableDeferred() }
        val actions = MissionActions(backgroundScope, repo)
        val reply = ask.replyFor("a")!!
        actions.answer(ask, reply)
        actions.answer(ask, reply)
        assertEquals(setOf("call"), actions.hidden.value)
        assertTrue(MissionUi.of(repo.missionState.value, actions.hidden.value).map!!.attention.isEmpty())
        repo.gate!!.complete(Unit)
        assertEquals(listOf<MissionChange>(reply), repo.fake.missionChanges)
        assertTrue(actions.hidden.value.isEmpty())
        assertTrue(repo.missionState.value.map!!.attention.isEmpty())
    }

    @Test
    fun `an answer that didn't get through comes back and says why`() = runTest(UnconfinedTestDispatcher()) {
        val repo = held().apply { fail = true }
        val actions = MissionActions(backgroundScope, repo)
        actions.answer(ask, ask.replyFor("a")!!)
        assertTrue(actions.hidden.value.isEmpty())
        assertEquals(1, MissionUi.of(repo.missionState.value, actions.hidden.value).map!!.attention.size)
        val message = actions.messages.first()
        assertTrue(message.isError && "offline" in message.text)
    }

    @Test
    fun `undo names the computer it was settled on, whichever is active by then`() = runTest(UnconfinedTestDispatcher()) {
        val repo = held()
        val actions = MissionActions(backgroundScope, repo)
        val first = repo.missionState.value.environmentId!!
        actions.settle(project)
        val message = actions.messages.first()
        repo.fake.mission.value = repo.fake.mission.value.copy(environmentId = "other")
        actions.undo(message)
        assertEquals(listOf(first, first), repo.sentTo)
        assertEquals(MissionChange.Settle(listOf("p"), settle = false), repo.fake.missionChanges.last())
    }

    @Test
    fun `words sent again after a failure are the same message`() = runTest(UnconfinedTestDispatcher()) {
        val repo = held().apply { fail = true }
        val actions = MissionActions(backgroundScope, repo)
        assertFalse(actions.say("env", "p", "Go on "))
        repo.fail = false
        assertTrue(actions.say("env", "p", "Go on"))
        assertTrue(actions.say("env", "p", "Go on"))
        val ids = repo.fake.missionChanges.map { (it as MissionChange.Say).clientActionId }
        assertEquals(ids[0], ids[1])
        assertTrue("said twice on purpose, it is two", ids[1] != ids[2])
    }

    @Test
    fun `what is on the desk is marked seen once`() = runTest(UnconfinedTestDispatcher()) {
        val repo = held()
        val actions = MissionActions(backgroundScope, repo)
        actions.saw(listOf(ask, ask.copy(sourceRef = "old", seenAt = 3)))
        actions.saw(listOf(ask))
        assertEquals(listOf<MissionChange>(MissionChange.Seen(AttentionKind.QUESTION, "call")), repo.fake.missionChanges)
    }

    @Test
    fun `Nova's proposal starts with the person's yes, once under one id`() = runTest(UnconfinedTestDispatcher()) {
        val repo = held()
        val actions = MissionActions(backgroundScope, repo)
        var ok = false
        actions.confirmStart("env", NovaCue.Start("dev", "Tidy", "Tidy up", "Dev", false), "id-1") { ok = it }
        assertTrue(ok)
        assertEquals(MissionStartRequest("dev", "Tidy", "Tidy up", MissionOrigin.NOVA, true, "id-1"), repo.fake.missionStarts.single())
    }

    @Test
    fun `history reads page by page, and a late page of an older search is dropped`() = runTest(UnconfinedTestDispatcher()) {
        val repo = held()
        val loader = HistoryLoader(repo)
        loader.first("env", null, "")
        loader.more(null, "")
        assertEquals(listOf("s0", "s1", "s2", "s3"), loader.state.value.rows.map { it.threadId })
        loader.more(null, "")
        assertEquals(null, loader.state.value.cursor)
        assertEquals(5, loader.state.value.rows.size)

        val slow = CompletableDeferred<Unit>()
        repo.ledgerGate += slow
        val late = async { loader.first("env", null, "") }
        loader.first("env", null, "Settled 3")
        slow.complete(Unit)
        late.await()
        advanceUntilIdle()
        assertEquals(listOf("s3"), loader.state.value.rows.map { it.threadId })
    }
}
