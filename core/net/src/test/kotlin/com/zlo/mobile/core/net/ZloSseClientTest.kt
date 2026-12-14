package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.GateDetailItem
import com.zlo.mobile.core.model.InboxStreamEvent
import com.zlo.mobile.core.model.StreamStatus
import com.zlo.mobile.core.model.ThreadStreamEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class ZloSseClientTest {
    private lateinit var server: MockWebServer
    private val sleeps = Collections.synchronizedList(mutableListOf<Long>())
    private val clock = AtomicLong(0)

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        sleeps.clear()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun client(clockStepMs: Long = 0) = ZloSseClient(
        baseClient = ZloHttp.baseClient { emptySet() },
        sleeper = { sleeps += it },
        clockMillis = { clock.addAndGet(clockStepMs) },
    )

    private val target get() = ApiTarget(server.url("/").toString().trimEnd('/'), "device-token-123")

    private fun sse(body: String) = MockResponse()
        .setHeader("Content-Type", "text/event-stream")
        .setBody(body)

    @Test
    fun http204StopsCleanlyWithoutRetry() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204))
        val events = withTimeout(10_000) {
            client().threadEvents(target, "thread-1", StreamLane("t")).toList()
        }
        assertEquals(1, server.requestCount)
        assertTrue(sleeps.isEmpty())
        val last = events.last() as ThreadStreamEvent.StatusChanged
        assertEquals(StreamStatus.CLOSED, last.status)
        assertEquals(SseCloseReason.SUPERSEDED, last.reason)
    }

    @Test
    fun http429EntersPollingFallbackHonoringRetryAfter() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "7"))
        server.enqueue(MockResponse().setResponseCode(204))
        val events = withTimeout(10_000) {
            client().inboxEvents(target, StreamLane("i")).toList()
        }
        val fallback = events.filterIsInstance<InboxStreamEvent.StatusChanged>()
            .first { it.status == StreamStatus.POLLING_FALLBACK }
        assertEquals(1, fallback.attempt)
        assertEquals(7, fallback.delaySeconds)
        assertEquals(1, sleeps.size)
        assertTrue("jittered pause ${sleeps[0]}", sleeps[0] in 5_600L..8_400L)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun http429WithoutRetryAfterPausesLongInsteadOfHammering() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(MockResponse().setResponseCode(204))
        val events = withTimeout(10_000) { client().threadEvents(target, "t", StreamLane("t")).toList() }
        val fallback = events.filterIsInstance<ThreadStreamEvent.StatusChanged>()
            .first { it.status == StreamStatus.POLLING_FALLBACK }
        assertEquals(ZloSseClient.RATE_LIMIT_PAUSE_SECONDS, fallback.delaySeconds)
        assertTrue(sleeps.single() >= 24_000L)
    }

    @Test
    fun lastEventIdIsResentOnReconnectAndAuthorizationHeaderIsSent() = runBlocking {
        server.enqueue(
            sse(
                "id: \"c-1\"\n" +
                    "data: {\"type\":\"running\",\"cursor\":\"c-1\",\"progress\":{\"turn_run_id\":\"r1\",\"summary\":\"thinking\"}}\n\n" +
                    ": keep-alive\n\n" +
                    "id: \"ka-9\"\n" +
                    "data: {\"type\":\"keep_alive\"}\n\n" +
                    "data: {\"type\":\"brand_new_event\",\"cursor\":\"c-2\",\"extra\":42}\n\n",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(204))
        val lane = StreamLane("android-thread")
        val events = withTimeout(10_000) { client().threadEvents(target, "thread/with slash", lane).toList() }

        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("Bearer device-token-123", first.getHeader("Authorization"))
        assertEquals("Bearer device-token-123", second.getHeader("Authorization"))
        assertEquals("text/event-stream", first.getHeader("Accept"))
        assertNull(first.getHeader("Last-Event-ID"))
        // The keep-alive frame carried id "ka-9" but never moves the cursor; last real frame's
        // JSON-encoded cursor wins so ZLO's serde_json::from_str cursor parser resumes cleanly.
        assertEquals("\"c-2\"", second.getHeader("Last-Event-ID"))
        assertTrue(first.requestUrl!!.encodedPath.endsWith("/threads/thread%2Fwith%20slash/events"))
        assertTrue(first.requestUrl.toString().contains("token").not())

        val firstUrl = first.requestUrl!!
        val secondUrl = second.requestUrl!!
        assertEquals(lane.connectionId, firstUrl.queryParameter("connection_id"))
        assertEquals(lane.connectionId, secondUrl.queryParameter("connection_id"))
        assertEquals("1", firstUrl.queryParameter("connection_generation"))
        assertEquals("2", secondUrl.queryParameter("connection_generation"))

        val frames = events.filterIsInstance<ThreadStreamEvent.Frame>()
        assertEquals(listOf("running", "brand_new_event"), frames.map { it.type })
        assertEquals("thinking", frames[0].progress?.summary)
        assertEquals("42", frames[1].rawPayload["extra"].toString())
        // Early clean EOF (not yet stable) → backoff step 1s with jitter.
        assertTrue(sleeps.single() in 800L..1_200L)
        assertTrue(events.any { it is ThreadStreamEvent.StatusChanged && it.status == StreamStatus.LIVE })
    }

    @Test
    fun keepAliveNeverOverwritesTheCursor() = runBlocking {
        server.enqueue(
            sse(
                "id: real-7\ndata: {\"type\":\"final_reply\",\"reply\":{\"turn_run_id\":\"r\",\"text\":\"done\"}}\n\n" +
                    "id: ka-8\ndata: {\"type\":\"keep_alive\"}\n\n",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(204))
        val events = withTimeout(10_000) { client().threadEvents(target, "t", StreamLane("t")).toList() }
        server.takeRequest()
        assertEquals("real-7", server.takeRequest().getHeader("Last-Event-ID"))
        val frame = events.filterIsInstance<ThreadStreamEvent.Frame>().single()
        assertEquals("done", frame.finalReply?.text)
    }

    @Test
    fun decodesCanonicalZloGatePromptHeadlineBodyAndApprovalContext() {
        val decoded = ZloSseClient.decodeThreadFrame(
            SseEvent(
                id = "\"cur-42\"",
                event = "gate",
                data = """
                    {
                      "cursor": "cur-42",
                      "type": "gate",
                      "prompt": {
                        "turn_run_id": "run-7",
                        "gate_ref": "gate-99",
                        "gate_kind": "approval",
                        "headline": "Allow shell command?",
                        "body": "The agent wants to run git status.",
                        "allow_always": true,
                        "approval_context": {
                          "tool_name": "shell.exec",
                          "reason": "Inspect workspace changes",
                          "details": [{"label": "Command", "value": "git status"}]
                        }
                      }
                    }
                """.trimIndent(),
            ),
        )
        assertEquals("\"cur-42\"", decoded.cursor)
        val frame = decoded.value as ThreadStreamEvent.Frame
        val gate = frame.gate!!
        assertEquals("run-7", gate.turnRunId)
        assertEquals("gate-99", gate.gateRef)
        assertEquals("approval", gate.gateKind)
        assertEquals("Allow shell command?", gate.title)
        assertEquals("The agent wants to run git status.", gate.summary)
        assertEquals("shell.exec", gate.capabilityId)
        assertTrue(gate.allowAlways)
        assertEquals(listOf(GateDetailItem("Command", "git status")), gate.details)
    }

    @Test
    fun cleanEofAfterLongLifetimeResumesImmediatelyWithoutBackoff() = runBlocking {
        server.enqueue(sse(": keep-alive\n\n"))
        server.enqueue(MockResponse().setResponseCode(204))
        // Every clock read advances 20s, so the connection counts as "open ≥15s".
        val events = withTimeout(10_000) { client(clockStepMs = 20_000).threadEvents(target, "t", StreamLane("t")).toList() }
        assertEquals(2, server.requestCount)
        assertTrue("no backoff expected, slept $sleeps", sleeps.isEmpty())
        assertTrue(events.none { it is ThreadStreamEvent.StatusChanged && it.status == StreamStatus.RECONNECTING })
    }

    @Test
    fun transientErrorsBackOffWithGrowingSteps() = runBlocking {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(503)) }
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "12"))
        server.enqueue(MockResponse().setResponseCode(204))
        val events = withTimeout(10_000) { client().threadEvents(target, "t", StreamLane("t")).toList() }
        val reconnects = events.filterIsInstance<ThreadStreamEvent.StatusChanged>()
            .filter { it.status == StreamStatus.RECONNECTING }
        assertEquals(listOf(1, 2, 4, 12), reconnects.map { it.delaySeconds })
        assertEquals(listOf(1, 2, 3, 4), reconnects.map { it.attempt })
        assertEquals(5, server.requestCount)
    }

    @Test
    fun unauthorizedStopsWithoutRetry() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        val events = withTimeout(10_000) { client().inboxEvents(target, StreamLane("i")).toList() }
        assertEquals(1, server.requestCount)
        assertEquals(InboxStreamEvent.Closed(SseCloseReason.UNAUTHORIZED), events.last())
        assertTrue(sleeps.isEmpty())
    }

    @Test
    fun inbox404IsUnsupported() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        val events = withTimeout(10_000) { client().inboxEvents(target, StreamLane("i")).toList() }
        assertEquals(InboxStreamEvent.Unsupported, events.last())
        assertEquals(1, server.requestCount)
        assertTrue(server.takeRequest().path!!.startsWith("/api/webchat/v2/inbox/events?connection_id="))
    }

    @Test
    fun inboxChangedEventsAreDecoded() = runBlocking {
        server.enqueue(sse("data: {\"kind\":\"inbox_changed\",\"thread_ids\":[\"a\",\"b\"]}\n\n"))
        val event = withTimeout(10_000) {
            client().inboxEvents(target, StreamLane("i")).first { it is InboxStreamEvent.Changed }
        }
        assertEquals(InboxStreamEvent.Changed(listOf("a", "b")), event)
    }

    @Test
    fun stoppingTheLaneCancelsAnOpenStreamImmediately() = runBlocking {
        server.enqueue(
            sse(": open\n\n" + ": ".repeat(50_000)).throttleBody(16, 1, TimeUnit.SECONDS),
        )
        val lane = StreamLane("t")
        val events = async(Dispatchers.Default) { client().threadEvents(target, "t", lane).toList() }
        // Wait until the request is in flight, then stop.
        server.takeRequest(5, TimeUnit.SECONDS)
        Thread.sleep(200)
        val started = System.nanoTime()
        lane.stop()
        val list = withTimeout(5_000) { events.await() }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("stop took ${elapsedMs}ms", elapsedMs < 3_000)
        val last = list.last() as ThreadStreamEvent.StatusChanged
        assertEquals(StreamStatus.CLOSED, last.status)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun newClaimSupersedesTheOldSubscription() = runBlocking {
        server.enqueue(sse(": open\n\n" + ": ".repeat(50_000)).throttleBody(16, 1, TimeUnit.SECONDS))
        server.enqueue(MockResponse().setResponseCode(204))
        val lane = StreamLane("t")
        val sse = client()
        val old = async(Dispatchers.Default) { sse.threadEvents(target, "thread-a", lane).toList() }
        server.takeRequest(5, TimeUnit.SECONDS)
        Thread.sleep(200)
        val newer = withTimeout(5_000) { sse.threadEvents(target, "thread-b", lane).toList() }
        val oldEvents = withTimeout(5_000) { old.await() }
        assertEquals(SseCloseReason.SUPERSEDED, (oldEvents.last() as ThreadStreamEvent.StatusChanged).reason)
        assertEquals(StreamStatus.CLOSED, (newer.last() as ThreadStreamEvent.StatusChanged).status)
        val secondRequest = server.takeRequest()
        assertTrue(secondRequest.path!!.contains("/threads/thread-b/events"))
        assertEquals("2", secondRequest.requestUrl!!.queryParameter("connection_generation"))
        assertEquals(lane.connectionId, secondRequest.requestUrl!!.queryParameter("connection_id"))
    }

    @Test
    fun sseParserFollowsTheSpec() {
        val p = SseParser()
        assertNull(p.feed(": comment"))
        assertNull(p.feed("event: gate"))
        assertNull(p.feed("id: 5"))
        assertNull(p.feed("data: {\"a\":"))
        assertNull(p.feed("data:1}"))
        assertEquals(SseEvent("5", "gate", "{\"a\":\n1}"), p.feed(""))
        assertNull(p.feed(""))
    }

    @Test
    fun sseClientUsesSixtySecondReadTimeoutWatchdog() {
        val sse = client()
        assertEquals(60_000, sse.http.readTimeoutMillis)
        assertEquals(0, sse.http.callTimeoutMillis)
        assertTrue("http://127.0.0.1".toHttpUrl().host.isNotEmpty())
    }
}
