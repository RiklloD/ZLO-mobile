package com.zlo.mobile.core.net

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.zlo.mobile.core.model.RouteKind
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.SavedRoute
import com.zlo.mobile.core.model.ThreadMoveState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

/**
 * "Continue on another computer" against the computers' wire contract
 * (`ironclaw_product_contracts::thread_move`): the phone reads the thread from the
 * active computer, posts it to the other and tells the first where it went.
 */
class ThreadMoveTest {
    private lateinit var studio: MockWebServer
    private lateinit var laptop: MockWebServer
    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var repo: RealZloRepository

    private val studioId = "env-studio"
    private val laptopId = "env-laptop"

    /** What each computer answers, in order, per path suffix; the last answer repeats. */
    private val exports = CopyOnWriteArrayList<MockResponse>()
    private val arrivals = CopyOnWriteArrayList<MockResponse>()
    @Volatile private var laptopSays = laptopId
    private val studioSeen = CopyOnWriteArrayList<Pair<String, JsonObject>>()
    private val laptopSeen = CopyOnWriteArrayList<RecordedRequest>()
    private val laptopBodies = CopyOnWriteArrayList<JsonObject>()

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun descriptor(id: String, label: String) =
        json("""{"environment_id":"$id","label":"$label","server_version":"1","protocol_version":1}""")

    private fun next(queue: MutableList<MockResponse>) = if (queue.size > 1) queue.removeAt(0) else queue.first()

    @Before
    fun setUp() {
        studio = MockWebServer()
        studio.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (request.method == "POST" && "/move/" in path) {
                    studioSeen += path to Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                }
                return when {
                    path.endsWith("/move/export") -> next(exports)
                    path.endsWith("/move/done") -> json("""{"ok":true}""")
                    path.endsWith("/inbox") -> json("""{"rows":[]}""")
                    else -> descriptor(studioId, "Studio")
                }
            }
        }
        laptop = MockWebServer()
        laptop.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method != "POST") return descriptor(laptopSays, "Laptop")
                laptopSeen += request
                laptopBodies += Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                return next(arrivals)
            }
        }
        studio.start()
        laptop.start()
        dir = Files.createTempDirectory("zlo-thread-move").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefs = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "test.preferences_pb") }
        val store = DataStoreConnectionStore(prefs, SecureTokenStore(prefs, FakeCipher()), null)
        fun env(id: String, label: String, server: MockWebServer) =
            SavedEnvironment(id, label, listOf(SavedRoute(RouteKind.LOCAL_DEV, server.url("/").toString().trimEnd('/'))))
        runBlocking {
            store.saveEnvironment(env(laptopId, "Laptop", laptop), "icd_laptop")
            store.saveEnvironment(env(studioId, "Studio", studio), "icd_studio")
        }
        val http = ZloHttp.baseClient(store::confirmedInsecureHosts)
        val api = ZloApiClient(http)
        repo = RealZloRepository(
            api, ZloSseClient(http), store, ActiveConnection(store, api), LocalInboxCache(dir), scope,
            ThreadMover(api, store, rateWaitMillis = 5),
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        studio.shutdown()
        laptop.shutdown()
        dir.deleteRecursively()
    }

    private suspend fun moved(): ThreadMoveState = withTimeout(10_000) {
        repo.moveThread("t1", "Release notes", laptopId)
        repo.threadMove.first { it != null && it !is ThreadMoveState.Sending }!!
    }

    @Test
    fun theThreadIsReadFromTheActiveComputerPostedToTheOtherAndMarkedThere() = runBlocking {
        val busy = json("""{"error":"rate_limited","kind":"rate_limited","retryable":true}""", 429)
        exports += json(
            """{"header":{"source_thread_id":"t1","runtime_id":"ironclaw","handoff":"Context handoff.","rows":2},
            "first_row":0,"rows":[{"kind":"user","content":"hi"}],"next_part":1}""",
        )
        exports += busy
        exports += json("""{"first_row":1,"rows":[{"kind":"assistant","content":"yo"}]}""")
        arrivals += json("""{"thread_id":"t9"}""")
        arrivals += busy
        arrivals += json("""{"thread_id":"t9","notes":["The folder ~/x is not on this computer"]}""")

        val state = moved()

        assertEquals(ThreadMoveState.Arrived("t1", "Release notes", laptopId, "Laptop", "t9"), state)
        // A computer that says "too many requests" is waited out: the second part was posted twice.
        assertEquals(3, laptopBodies.size)
        assertTrue(laptopSeen.all { it.path == "/api/webchat/v2/thread-arrivals" })
        assertTrue(laptopSeen.all { it.getHeader("Authorization") == "Bearer icd_laptop" })
        val first = laptopBodies[0]
        assertEquals(studioId, first["from_environment_id"]!!.jsonPrimitive.content)
        assertEquals("Studio", first["from_label"]!!.jsonPrimitive.content)
        assertEquals("false", first["done"]!!.jsonPrimitive.content)
        // Part 0's header goes with every part; only the last part says the thread is whole.
        val last = laptopBodies[2]
        assertEquals("t1", last["header"]!!.jsonObject["source_thread_id"]!!.jsonPrimitive.content)
        assertEquals("1", last["first_row"]!!.jsonPrimitive.content)
        assertEquals("true", last["done"]!!.jsonPrimitive.content)
        assertNull(last["file"])
        val (donePath, done) = studioSeen.last()
        assertEquals("/api/webchat/v2/threads/t1/move/done", donePath)
        assertEquals(
            Json.parseToJsonElement("""{"to_environment_id":"$laptopId","to_label":"Laptop","to_thread_id":"t9"}"""),
            done,
        )
    }

    @Test
    fun aWorkingThreadIsRefusedBeforeAnythingReachesTheOtherComputer() = runBlocking {
        exports += json("""{"ok":false,"error":"thread_running","message":"This thread is still working. Send it once the turn ends."}""")
        arrivals += json("""{"thread_id":"t9"}""")

        val state = moved() as ThreadMoveState.Failed

        assertEquals("This thread is still working. Send it once the turn ends.", state.why)
        assertTrue(laptopSeen.isEmpty())
        assertTrue(studioSeen.none { it.first.endsWith("/move/done") })
        // The failure stays until the person closes it or sends again.
        repo.clearThreadMove()
        assertNull(repo.threadMove.value)
    }

    @Test
    fun anAddressThatIsNowAnotherComputerNeverGetsTheThreadOrTheToken() = runBlocking {
        laptopSays = "env-someone-else"
        exports += json("""{"header":{"source_thread_id":"t1","runtime_id":"ironclaw","handoff":"x","rows":0}}""")
        arrivals += json("""{"thread_id":"t9"}""")

        val state = moved()

        assertTrue(state is ThreadMoveState.Failed)
        assertTrue(laptopSeen.isEmpty())
        assertTrue(studioSeen.isEmpty())
    }
}
