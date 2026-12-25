package com.zlo.mobile.core.net

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.zlo.mobile.core.model.AttentionKind
import com.zlo.mobile.core.model.AttentionReply
import com.zlo.mobile.core.model.GardenPlace
import com.zlo.mobile.core.model.MissionChange
import com.zlo.mobile.core.model.MissionOrigin
import com.zlo.mobile.core.model.MissionPresentAction
import com.zlo.mobile.core.model.MissionStartRequest
import com.zlo.mobile.core.model.MissionSupport
import com.zlo.mobile.core.model.RouteKind
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.SavedRoute
import com.zlo.mobile.core.model.ZloError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Mission Control against the server's wire contract, and against computers that don't have it. */
class MissionSyncTest {
    private lateinit var server: MockWebServer
    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var store: DataStoreConnectionStore
    private lateinit var cache: LocalInboxCache
    private lateinit var api: ZloApiClient
    private lateinit var http: okhttp3.OkHttpClient
    private lateinit var repo: RealZloRepository

    private val envId = "0f6c2d0e-3b0a-4a51-9b7e-6b1c8f1f2a10"

    @Volatile private var mapBody: String? = map(1, "Release")
    @Volatile private var mapDelayMs = 0L
    @Volatile private var missionEvents: String? = null
    private val missionStreams = AtomicInteger()
    private val inboxStreams = AtomicInteger()
    private val mapReads = AtomicInteger()
    private val asked = CopyOnWriteArrayList<Pair<String, String>>()

    private fun map(revision: Int, title: String, attention: String = "", id: String = "p", goal: String? = null) =
        """{"revision":$revision,"profiles":[{"profile_id":"dev","display_name":"Dev","projects":[{"project_id":"$id","lead_thread_id":"$id",
        "title":"$title","goal":${goal?.let { """{"objective":"$it"}""" } ?: "null"},"state":"open","last_activity_at":1,"engine":{"runtime_id":"codex"}}]}],"attention":[$attention]}"""

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().substringBefore('?')
                if (request.method == "POST") asked += path to request.body.readUtf8()
                return when {
                    path.endsWith("/mission/events") -> {
                        val body = missionEvents
                        when {
                            mapBody == null -> json("""{"error":"not_found"}""", 404)
                            body == null || missionStreams.getAndIncrement() > 0 -> MockResponse().setResponseCode(204)
                            else -> MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body)
                                .setBodyDelay(700, TimeUnit.MILLISECONDS)
                        }
                    }
                    path.endsWith("/inbox/events") -> {
                        inboxStreams.incrementAndGet()
                        MockResponse().setResponseCode(204)
                    }
                    path.endsWith("/mission/map") -> {
                        mapReads.incrementAndGet()
                        mapBody?.let { json(it).setHeadersDelay(mapDelayMs, TimeUnit.MILLISECONDS) } ?: json("""{"error":"not_found"}""", 404)
                    }
                    path.endsWith("/mission/ledger") -> {
                        asked += request.path.orEmpty() to ""
                        json("""{"rows":[{"thread_id":"s","profile_id":"dev","title":"Old","settled_at":5,"last_activity_at":4}],"next_cursor":"n","total_count":9}""")
                    }
                    path.endsWith("/mission/start") -> json("""{"thread_id":"new","profile_id":"dev","needs_confirmation":false}""")
                    path.endsWith("/nova/thread") -> json("""{"thread_id":"nova-1","profile_id":"nova"}""")
                    path.endsWith("/session") -> json("""{"tenant_id":"t","user_id":"u","session_channel_extension_id":"web"}""")
                    path.contains("/mission/") -> json("""{"revision":2}""")
                    path.contains("/inbox") -> json("""{"rows":[],"profiles":[]}""")
                    path.contains("/api/") -> json("""{"thread_id":"p"}""")
                    else -> json(ZloApiClientTest.DESCRIPTOR)
                }
            }
        }
        server.start()
        dir = Files.createTempDirectory("zlo-mission-sync").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefs = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "test.preferences_pb") }
        store = DataStoreConnectionStore(prefs, SecureTokenStore(prefs, FakeCipher()), null)
        val origin = server.url("/").toString().trimEnd('/')
        runBlocking {
            store.saveEnvironment(SavedEnvironment(envId, "Studio", listOf(SavedRoute(RouteKind.LOCAL_DEV, origin))), "icd_secret")
        }
        http = ZloHttp.baseClient(store::confirmedInsecureHosts)
        api = ZloApiClient(http)
        cache = LocalInboxCache(dir)
        repo = repository()
    }

    private fun repository() = RealZloRepository(api, ZloSseClient(http), store, ActiveConnection(store, api), cache, scope)

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
        dir.deleteRecursively()
    }

    private fun title() = repo.missionState.value.map?.profiles?.single()?.projects?.single()?.title

    private suspend fun awaitSupport(support: MissionSupport) =
        withTimeout(10_000) { repo.missionState.first { it.support == support && it.fresh } }

    private fun lastPost(end: String): JsonElement = Json.parseToJsonElement(asked.last { it.first.endsWith(end) }.second)

    @Test
    fun `every change is what the server expects`() = runBlocking {
        awaitSupport(MissionSupport.SUPPORTED)
        suspend fun sends(change: MissionChange, path: String, body: String) {
            repo.changeMission(envId, change).getOrThrow()
            assertEquals(Json.parseToJsonElement(body), lastPost(path))
        }
        sends(MissionChange.MarkRead("p"), "/mission/projects/read", """{"thread_id":"p"}""")
        sends(MissionChange.Settle(listOf("p"), true), "/mission/projects/settle", """{"thread_ids":["p"],"settle":true}""")
        sends(MissionChange.Seen(AttentionKind.CLI_APPROVAL, "g"), "/mission/attention/mark", """{"kind":"cli_approval","source_ref":"g","action":"seen"}""")
        sends(MissionChange.Drop("d1"), "/mission/keep", """{"action":"drop","id":"d1"}""")
        sends(MissionChange.HoldWord("dev", "Metric units"), "/mission/keep", """{"action":"rule","profile_id":"dev","text":"Metric units"}""")
        sends(MissionChange.Keep("p", true), "/inbox/p", """{"action":"pin"}""")
        sends(AttentionReply.RunCheck("p", 3), "/threads/p/goal", """{"check_action":"run_now","check_revision":3}""")
        sends(AttentionReply.DeclineRequest("r1"), "/api/agent-requests/r1", """{"action":"decline"}""")

        repo.changeMission(envId, AttentionReply.Gate("p", "run", "gate:1", approve = true, always = true)).getOrThrow()
        lastPost("/threads/p/runs/run/gates/gate:1/resolve").toString().let {
            assertTrue(it, "\"approved\"" in it && "\"always\":true" in it)
        }
        repo.changeMission(envId, AttentionReply.Answer("p", "run", "call", "q1", "Blue", asChoice = true)).getOrThrow()
        lastPost("/gates/gate:external_tool-call/resolve").toString().let {
            assertTrue(it, "\"answered\"" in it && "\"answer\":{\"values\":{\"q1\":[\"Blue\"]}}" in it)
        }
        repo.changeMission(envId, AttentionReply.Continue("p", null)).getOrThrow()
        lastPost("/channels/web/messages").toString().let { assertTrue(it, "Continue from where you stopped." in it) }

        val started = repo.startMission(envId, MissionStartRequest("dev", "Do it", origin = MissionOrigin.NOVA, confirmed = true, clientActionId = "a")).getOrThrow()
        assertEquals("new", started.threadId)
        assertEquals(Json.parseToJsonElement("""{"profile_id":"dev","prompt":"Do it","origin":"nova","confirmed":true,"client_action_id":"a"}"""), lastPost("/mission/start"))
        assertEquals("nova-1", repo.novaThread(envId, GardenPlace(profileId = "dev")).getOrThrow().threadId)
        assertEquals(Json.parseToJsonElement("""{"from":{"profile_id":"dev"}}"""), lastPost("/nova/thread"))
        repo.missionLedger(envId, "dev", " old ", "c1", 40).getOrThrow().let { assertEquals("n", it.nextCursor) }
        assertTrue(asked.any { it.first == "/api/webchat/v2/mission/ledger?profile_id=dev&query=old&cursor=c1&limit=40" })
    }

    @Test
    fun `an answer for another computer is refused and never sent`() = runBlocking {
        awaitSupport(MissionSupport.SUPPORTED)
        val result = repo.changeMission("another-computer", AttentionReply.Gate("p", "run", "gate:1", approve = true))
        assertTrue(result.exceptionOrNull() is ZloError.Refused)
        assertTrue(asked.none { "/gates/" in it.first })
    }

    @Test
    fun `an older computer keeps its inbox stream and is not asked for a mission one`() = runBlocking {
        mapBody = null
        repo.refreshMission()
        awaitSupport(MissionSupport.UNSUPPORTED)
        assertNull(repo.missionState.value.map)
        val listening = launch { repo.observeInboxEvents().collect { } }
        withTimeout(10_000) { while (inboxStreams.get() == 0) delay(20) }
        assertEquals(0, missionStreams.get())
        listening.cancel()
    }

    @Test
    fun `one stream tells of what is being done, what changed, and what Nova asks`() = runBlocking {
        awaitSupport(MissionSupport.SUPPORTED)
        missionEvents = """
            data: {"revision":2,"kind":"activity","live_verb":{"thread_id":"p","verb":"Running tests","activity_seq":4,"plan":{"done":1,"total":3}}}

            data: {"revision":3,"kind":"present","present":{"action":"confirm_start","profile_id":"dev","pending_start":{"profile_id":"dev","prompt":"Tidy up"}}}


        """.trimIndent()
        val listening = launch { repo.observeInboxEvents().collect { } }
        withTimeout(10_000) {
            repo.missionState.first { it.map?.profiles?.single()?.projects?.single()?.liveVerb == "Running tests" }
            val nova = repo.novaDirective.first { it != null }!!
            assertEquals(MissionPresentAction.CONFIRM_START, nova.directive.action)
            assertEquals("Tidy up", nova.directive.pendingStart!!.prompt)
            // A goal edited on the existing project is not a new start.
            mapBody = map(4, "Release", goal = "Tidy up")
            repo.refreshMission().getOrThrow()
            assertEquals(nova, repo.novaDirective.value)
            // A second client accepted this proposal. The phone must not still offer Start.
            mapBody = map(5, "New work", id = "new", goal = "Tidy up")
            repo.refreshMission().getOrThrow()
            val matched = repo.novaDirective.value!!
            assertEquals("new", matched.matchingProjectId)
            repo.clearNovaDirective(nova.id)
            assertNull(repo.novaDirective.value)
        }
        assertEquals("the lane carries one stream", 0, inboxStreams.get())
        listening.cancel()
    }

    @Test
    fun `a map that was read before an answer cannot bring the question back`() = runBlocking {
        val question = """{"kind":"question","source_ref":"q","thread_id":"p","root_thread_id":"p","profile_id":"dev","question":"?","raised_at":1}"""
        mapBody = map(1, "Release", question)
        repo.refreshMission()
        withTimeout(10_000) { repo.missionState.first { it.map?.attention?.size == 1 } }
        mapDelayMs = 700
        val old = async { repo.refreshMission() }
        delay(200)
        mapDelayMs = 0
        mapBody = map(2, "Release")
        repo.changeMission(envId, AttentionReply.Answer("p", "run", "q", "f", "Yes", asChoice = false)).getOrThrow()
        assertEquals(0, repo.missionState.value.map!!.attention.size)
        old.await()
        assertEquals(0, repo.missionState.value.map!!.attention.size)
    }

    @Test
    fun `a cold start shows the map it kept, and marks it as old until the computer answers`() = runBlocking {
        awaitSupport(MissionSupport.SUPPORTED)
        withTimeout(10_000) { while (cache.readMission(envId) == null) delay(20) }
        mapBody = map(9, "Newer")
        mapDelayMs = 900
        repo = repository()
        withTimeout(800) { repo.missionState.first { it.map != null } }
        assertEquals("Release", title())
        assertEquals(false, repo.missionState.value.fresh)
        withTimeout(10_000) { repo.missionState.first { it.fresh } }
        assertEquals("Newer", title())
    }
}
