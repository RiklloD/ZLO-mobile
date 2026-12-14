package com.zlo.mobile.core.net

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.zlo.mobile.core.model.InboxAction
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.RouteKind
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.SavedRoute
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
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The inbox against the server's wire contract: what a settle sends, what the phone
 * shows after it, and that a change made on the computer reaches the phone by itself.
 */
class InboxSyncTest {
    private lateinit var server: MockWebServer
    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var repo: RealZloRepository
    private lateinit var cache: LocalInboxCache

    private val envId = "0f6c2d0e-3b0a-4a51-9b7e-6b1c8f1f2a10"

    /** What `GET /inbox` answers right now, and how long it takes to. */
    @Volatile private var inboxBody = inbox("inbox")
    @Volatile private var inboxDelayMs = 0L
    @Volatile private var mutateCode = 200
    @Volatile private var eventsBody: String? = null
    private val posts = CopyOnWriteArrayList<RecordedRequest>()
    private val inboxReads = AtomicInteger()
    private val eventStreams = AtomicInteger()

    private fun inbox(stateOfOne: String) =
        """{"rows":[{"thread_id":"th-1","title":"Release notes","profile_id":"dev","state":"$stateOfOne","last_activity_at":5},
        {"thread_id":"th-2","title":"Side chat","profile_id":"dev","state":"inbox","last_activity_at":4,"side_chat_of":"th-1"}],
        "profiles":[{"profile_id":"dev","display_name":"Dev"}]}"""

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().substringBefore('?')
                return when {
                    path == "/api/webchat/v2/inbox/events" -> {
                        val body = eventsBody
                        if (body == null || eventStreams.getAndIncrement() > 0) {
                            MockResponse().setResponseCode(204) // superseded: the client stops for good
                        } else {
                            MockResponse().setHeader("Content-Type", "text/event-stream")
                                .setBody(body).setBodyDelay(EVENT_AFTER_MS, TimeUnit.MILLISECONDS)
                        }
                    }
                    path == "/api/webchat/v2/inbox" -> {
                        inboxReads.incrementAndGet()
                        json(inboxBody).setHeadersDelay(inboxDelayMs, TimeUnit.MILLISECONDS)
                    }
                    path.startsWith("/api/webchat/v2/inbox/") -> {
                        posts += request
                        if (mutateCode == 200) json(inbox("settled")) else json("""{"error":"boom"}""", mutateCode)
                    }
                    else -> json(ZloApiClientTest.DESCRIPTOR)
                }
            }
        }
        server.start()
        dir = Files.createTempDirectory("zlo-inbox-sync").toFile()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefs = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "test.preferences_pb") }
        val store = DataStoreConnectionStore(prefs, SecureTokenStore(prefs, FakeCipher()), null)
        val origin = server.url("/").toString().trimEnd('/')
        runBlocking {
            store.saveEnvironment(SavedEnvironment(envId, "Studio", listOf(SavedRoute(RouteKind.LOCAL_DEV, origin))), "icd_secret")
        }
        val http = ZloHttp.baseClient(store::confirmedInsecureHosts)
        val api = ZloApiClient(http)
        cache = LocalInboxCache(dir)
        repo = RealZloRepository(api, ZloSseClient(http), store, ActiveConnection(store, api), cache, scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
        dir.deleteRecursively()
    }

    private fun stateOfOne() = repo.inboxState.value.rows.firstOrNull { it.threadId == "th-1" }?.state

    private suspend fun awaitState(state: InboxState) = withTimeout(10_000) {
        repo.inboxState.first { rows -> rows.rows.any { it.threadId == "th-1" && it.state == state } }
    }

    @Test
    fun settleSendsTheServersRequestAndShowsItsAnswer() = runBlocking {
        awaitState(InboxState.INBOX)
        assertEquals("th-1", repo.inboxState.value.rows.single { it.sideChatOf != null }.sideChatOf)

        val answer = repo.mutateInbox("th-1", InboxAction.SETTLE).getOrThrow()

        val post = posts.single()
        assertEquals("POST", post.method)
        assertEquals("/api/webchat/v2/inbox/th-1", post.path)
        assertEquals("Bearer icd_secret", post.getHeader("Authorization"))
        // The server rejects unknown fields: the body is the action and nothing else.
        val body = Json.parseToJsonElement(post.body.readUtf8()).jsonObject
        assertEquals(setOf("action"), body.keys)
        assertEquals("settle", body["action"]!!.jsonPrimitive.content)
        assertEquals(InboxState.SETTLED, answer.rows.first().state)
        assertEquals(InboxState.SETTLED, stateOfOne())
        assertEquals(InboxState.SETTLED, cache.read(envId)!!.rows.first().state)

        repo.mutateInbox("th-1", InboxAction.UNSETTLE)
        assertEquals("unsettle", Json.parseToJsonElement(posts.last().body.readUtf8()).jsonObject["action"]!!.jsonPrimitive.content)
    }

    @Test
    fun aFailedSettleIsReportedAndChangesNothing() = runBlocking {
        awaitState(InboxState.INBOX)
        mutateCode = 500
        val result = repo.mutateInbox("th-1", InboxAction.SETTLE)
        assertTrue(result.isFailure)
        assertEquals(InboxState.INBOX, stateOfOne())
    }

    @Test
    fun aReadThatStartedBeforeASettleCannotBringTheRowBack() = runBlocking {
        awaitState(InboxState.INBOX)
        // A refresh is on the wire, still carrying the old list, while the settle is answered.
        inboxDelayMs = 700
        val staleRead = async { repo.refreshInbox() }
        delay(200)
        repo.mutateInbox("th-1", InboxAction.SETTLE).getOrThrow()
        assertEquals(InboxState.SETTLED, stateOfOne())

        assertEquals(InboxState.INBOX, staleRead.await().getOrThrow().rows.first().state)
        assertEquals(InboxState.SETTLED, stateOfOne())
        assertEquals(InboxState.SETTLED, cache.read(envId)!!.rows.first().state)
    }

    @Test
    fun anInboxChangedEventRefetchesTheInbox() = runBlocking {
        awaitState(InboxState.INBOX)
        eventsBody = "data: {\"kind\":\"inbox_changed\",\"thread_ids\":[\"th-1\"]}\n\n"
        val readsBefore = inboxReads.get()
        val collector = launch { repo.observeInboxEvents().collect { } }

        // The stream opens and the inbox is read once for that. Then the thread is settled on the
        // computer; nothing tells the phone until the event arrives.
        delay(EVENT_AFTER_MS / 2)
        assertEquals(readsBefore + 1, inboxReads.get())
        inboxBody = inbox("settled")
        assertEquals(InboxState.INBOX, stateOfOne())

        awaitState(InboxState.SETTLED)
        assertEquals(readsBefore + 2, inboxReads.get())
        collector.cancel()
    }

    private companion object {
        const val EVENT_AFTER_MS = 1_500L
    }
}
