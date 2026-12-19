package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.GateResolution
import com.zlo.mobile.core.model.InboxAction
import com.zlo.mobile.core.model.InboxStatus
import com.zlo.mobile.core.model.PairClient
import com.zlo.mobile.core.model.PairingMethod
import com.zlo.mobile.core.model.ThreadGitAction
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.model.ZloJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ZloApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var api: ZloApiClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        api = ZloApiClient(ZloHttp.baseClient { emptySet() })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private val origin get() = server.url("/").toString().trimEnd('/')
    private val target get() = ApiTarget(origin, "icd_dev_secret")

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun RecordedRequest.jsonBody(): JsonObject =
        ZloJson.instance.parseToJsonElement(body.readUtf8()).jsonObject

    @Test
    fun descriptorProbeReadsWellKnownWithoutCredentials() = runBlocking {
        server.enqueue(json(DESCRIPTOR))
        val d = api.fetchDescriptor(origin)
        assertEquals("0f6c2d0e-3b0a-4a51-9b7e-6b1c8f1f2a10", d.environmentId)
        assertEquals("Studio", d.label)
        assertEquals(1, d.protocolVersion)
        assertEquals(listOf(PairingMethod.ONE_TIME_CODE, PairingMethod.TAILNET_IDENTITY), d.pairing)
        assertEquals("https://studio.tailabc123.ts.net", d.tailnetUrl)
        val req = server.takeRequest()
        assertEquals("/.well-known/ironclaw/environment", req.path)
        assertNull(req.getHeader("Authorization"))
    }

    @Test
    fun pairingRedeemsCodeAndTailnetIdentity() = runBlocking {
        server.enqueue(json(PAIRED))
        server.enqueue(json(PAIRED))
        val client = PairClient(label = "Pixel 10", appVersion = "0.1.0")
        val paired = api.redeemPairingCode(origin, "7KQ2-M9XD-4TRA", client)
        assertEquals("icd_0123_s3cr3t", paired.token)
        api.pairByTailnet(origin, client)

        val codeReq = server.takeRequest()
        assertEquals("POST", codeReq.method)
        assertEquals("/api/auth/pair", codeReq.path)
        val body = codeReq.jsonBody()
        assertEquals("7KQ2-M9XD-4TRA", body["code"]!!.jsonPrimitive.content)
        assertEquals("Pixel 10", body["client"]!!.jsonObject["label"]!!.jsonPrimitive.content)
        assertEquals("Android", body["client"]!!.jsonObject["os"]!!.jsonPrimitive.content)

        val tailReq = server.takeRequest()
        assertEquals("/api/auth/pair/tailnet", tailReq.path)
        assertTrue(tailReq.jsonBody().containsKey("client"))
    }

    @Test
    fun invalidPairingCodeBecomesFriendlyRefusal() = runBlocking {
        server.enqueue(json("""{"error":"invalid_code"}""", 400))
        try {
            api.redeemPairingCode(origin, "AAAA-AAAA-AAAA", PairClient("p"))
            fail()
        } catch (e: ZloError.Refused) {
            assertEquals("invalid_code", e.code)
            assertTrue(e.message.contains("zlo pair"))
        }
    }

    @Test
    fun sessionThenSendMessageUsesSessionChannelAndBearerHeader() = runBlocking {
        server.enqueue(json("""{"tenant_id":"t","user_id":"u","session_channel_extension_id":"web-app","unknown_new":true}"""))
        server.enqueue(json("""{"outcome":"submitted","thread_id":"th-1","run_id":"run-9","delivery":"started"}"""))

        val session = api.session(target)
        assertEquals("web-app", session.sessionChannelExtensionId)
        val ack = api.sendMessage(target, session.sessionChannelExtensionId!!, "th-1", "hello", emptyList(), "cai-1")
        assertEquals("run-9", ack.runId)

        val s = server.takeRequest()
        assertEquals("/api/webchat/v2/session", s.path)
        assertEquals("Bearer icd_dev_secret", s.getHeader("Authorization"))
        val send = server.takeRequest()
        assertEquals("/api/webchat/v2/channels/web-app/messages", send.path)
        assertEquals("Bearer icd_dev_secret", send.getHeader("Authorization"))
        assertFalse(send.requestUrl.toString().contains("icd_dev_secret"))
        val body = send.jsonBody()
        assertEquals("cai-1", body["client_action_id"]!!.jsonPrimitive.content)
        assertEquals("th-1", body["thread_id"]!!.jsonPrimitive.content)
        assertEquals("hello", body["content"]!!.jsonPrimitive.content)
        assertFalse(body.containsKey("attachments"))
    }

    @Test
    fun inboxDecodesRowsAndMutationPostsAction() = runBlocking {
        server.enqueue(json(INBOX))
        server.enqueue(json(INBOX))
        val read = api.inboxIfChanged(target, null)!!
        val inbox = read.inbox
        assertTrue(read.raw.contains("th-1"))
        assertEquals(2, inbox.rows.size)
        assertEquals(InboxStatus.NEEDS_INPUT, inbox.rows[0].status)
        assertEquals("th-0", inbox.rows[1].parentThreadId)
        assertEquals("Dev", inbox.profiles.single().section)

        api.mutateInbox(target, "th-1", InboxAction.SNOOZE, 1_700_000_000_000)
        assertEquals("/api/webchat/v2/inbox", server.takeRequest().path)
        val mutate = server.takeRequest()
        assertEquals("/api/webchat/v2/inbox/th-1", mutate.path)
        val body = mutate.jsonBody()
        assertEquals("snooze", body["action"]!!.jsonPrimitive.content)
        assertEquals("1700000000000", body["until"]!!.jsonPrimitive.content)
    }

    @Test
    fun inboxSendsHeldEtagAndTreats304AsUnchanged() = runBlocking {
        server.enqueue(json(INBOX).setHeader("ETag", "\"sha256-abc\""))
        server.enqueue(MockResponse().setResponseCode(304).setHeader("ETag", "\"sha256-abc\""))
        val first = api.inboxIfChanged(target, null)!!
        assertEquals("\"sha256-abc\"", first.etag)
        assertEquals(null, server.takeRequest().getHeader("If-None-Match"))
        assertEquals(null, api.inboxIfChanged(target, first.etag))
        assertEquals("\"sha256-abc\"", server.takeRequest().getHeader("If-None-Match"))
    }

    @Test
    fun scopeRequired403BecomesScopeRequired() = runBlocking {
        server.enqueue(json("""{"error":"scope_required","scope":"orchestration:write"}""", 403))
        try {
            api.mutateQueue(target, "th-1", "hold", null, null, null)
            fail("expected ScopeRequired")
        } catch (e: ZloError.ScopeRequired) {
            assertEquals("orchestration:write", e.scope)
        }
    }

    @Test
    fun okFalseRefusalBecomesRefused() = runBlocking {
        server.enqueue(json("""{"ok":false,"error":"not_queued","message":"Already sent."}"""))
        try {
            api.mutateQueue(target, "th-1", "remove", "q1", null, null)
            fail("expected Refused")
        } catch (e: ZloError.Refused) {
            assertEquals("not_queued", e.code)
            assertEquals("Already sent.", e.message)
        }
        val body = server.takeRequest().jsonBody()
        assertEquals("remove", body["action"]!!.jsonPrimitive.content)
        assertEquals("q1", body["item_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun statusCodesMapToTypedErrors() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "5"))
        server.enqueue(json("""{"error":"thread_not_found"}""", 404))
        server.enqueue(json("""{"error":"internal","kind":"storage_unavailable"}""", 500))
        assertTrue(runCatching { api.session(target) }.exceptionOrNull() is ZloError.Unauthorized)
        val limited = runCatching { api.inbox(target) }.exceptionOrNull()
        assertEquals(5, (limited as ZloError.RateLimited).retryAfterSeconds)
        assertTrue(runCatching { api.timeline(target, "x", 80, null) }.exceptionOrNull() is ZloError.NotFound)
        val http = runCatching { api.providers(target) }.exceptionOrNull() as ZloError.Http
        assertEquals(500, http.statusCode)
        assertTrue(http.message.startsWith("Storage unavailable"))
    }

    @Test
    fun unreachableHostIsUnreachable() = runBlocking {
        val deadOrigin = origin
        server.shutdown()
        val e = runCatching { api.fetchDescriptor(deadOrigin, 2_000) }.exceptionOrNull()
        assertTrue("got $e", e is ZloError.Unreachable)
    }

    @Test
    fun cleartextBlockedSurfacesAsTypedError() = runBlocking {
        val e = runCatching { api.fetchDescriptor("http://192.168.1.50:3000") }.exceptionOrNull()
        assertTrue("got $e", e is ZloError.CleartextBlocked)
        assertEquals("192.168.1.50", (e as ZloError.CleartextBlocked).host)
    }

    @Test
    fun idsArePercentEncodedAsSinglePathSegmentsAndQueriesBuilt() = runBlocking {
        server.enqueue(json("""{"thread":{"thread_id":"a/b"},"messages":[],"next_cursor":"n2"}"""))
        server.enqueue(json("""{"patch":"diff","truncated":false}"""))
        val page = api.timeline(target, "a/b", 40, "c 1")
        assertEquals("n2", page.nextCursor)
        api.gitDiff(target, "th", com.zlo.mobile.core.model.GitDiffScope.STAGED, "src/Main.kt")
        assertEquals("/api/webchat/v2/threads/a%2Fb/timeline?limit=40&cursor=c%201", server.takeRequest().path)
        val git = server.takeRequest().requestUrl!!
        assertEquals("diff", git.queryParameter("view"))
        assertEquals("staged", git.queryParameter("scope"))
        assertEquals("src/Main.kt", git.queryParameter("path"))
    }

    @Test
    fun gateResolutionBodiesMatchTheContract() = runBlocking {
        server.enqueue(json("{}"))
        server.enqueue(json("{}"))
        api.resolveGate(target, "th", "run", "gate-1", GateResolution.APPROVED, always = true, feedback = null)
        api.resolveGate(target, "th", "run", "gate-1", GateResolution.DECLINED, always = true, feedback = "  use staging ")
        val approve = server.takeRequest()
        assertEquals("/api/webchat/v2/threads/th/runs/run/gates/gate-1/resolve", approve.path)
        val a = approve.jsonBody()
        assertEquals("approved", a["resolution"]!!.jsonPrimitive.content)
        assertEquals("true", a["always"]!!.jsonPrimitive.content)
        assertTrue(a["client_action_id"]!!.jsonPrimitive.content.isNotBlank())
        val d = server.takeRequest().jsonBody()
        assertEquals("declined", d["resolution"]!!.jsonPrimitive.content)
        assertFalse(d.containsKey("always"))
        assertEquals("use staging", d["feedback"]!!.jsonPrimitive.content)
    }

    @Test
    fun agentRequestsAreNormalizedFromTheWireShape() = runBlocking {
        server.enqueue(
            json(
                """{"requests":[{"request_id":"req-1","thread_id":"th-1","thread_title":"Deploy","status":"pending",
                "created_at":1700000000,"expires_at":1700003600,"kind":"secret","label":"API_KEY","reason":"Needed to deploy",
                "delivery":"secret_ref"}]}""",
            ),
        )
        server.enqueue(json("""{"request_id":"req-1"}"""))
        val items = api.agentRequests(target)
        val item = items.single()
        assertEquals("req-1", item.id)
        assertEquals("Needed to deploy", item.prompt)
        assertEquals("Deploy", item.title)
        assertEquals("API_KEY", item.label)
        assertEquals("1700000000", item.createdAt)
        api.answerAgentRequest(target, "req-1", "secret", "s3cr3t", approve = true)
        server.takeRequest()
        val answer = server.takeRequest()
        assertEquals("/api/agent-requests/req-1", answer.path)
        val body = answer.jsonBody()
        assertEquals("secret", body["action"]!!.jsonPrimitive.content)
        assertEquals("s3cr3t", body["value"]!!.jsonPrimitive.content)
    }

    @Test
    fun historySearchUsesQueryParamAndMapsThreads() = runBlocking {
        server.enqueue(
            json(
                """{"mode":"discover","query":"sse","index_complete":true,"threads":[
                {"thread_id":"th-9","title":"Flaky SSE","origin":"native","hits":[{"thread_id":"th-9","message_id":"m","sequence":3,
                "role":"user","snippet":"the SSE test flakes"}]}]}""",
            ),
        )
        val hits = api.searchHistory(target, "sse")
        assertEquals("th-9", hits.single().threadId)
        assertEquals("the SSE test flakes", hits.single().snippet)
        assertEquals("/api/webchat/v2/history/search?query=sse", server.takeRequest().path)
    }

    @Test
    fun devicesListRevokeAndMintCode() = runBlocking {
        server.enqueue(
            json(
                """{"devices":[{"device_id":"d1","label":"Pixel","paired_by":"tailnet_identity","created_at":"2026-12-01T00:00:00Z",
                "last_seen_at":"2026-12-14T10:00:00Z","current":true},{"device_id":"d2","label":"iPad","paired_by":"one_time_code","created_at":"x"}]}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(json("""{"code":"7KQ2-M9XD-4TRA","expires_at":"2026-12-14T12:30:00Z"}"""))
        val devices = api.devices(target)
        assertEquals(listOf("d1", "d2"), devices.map { it.deviceId })
        assertTrue(devices[0].current)
        api.revokeDevice(target, "d2")
        val code = api.mintPairingCode(target)
        assertEquals("7KQ2-M9XD-4TRA", code.code)
        assertEquals("/api/auth/devices", server.takeRequest().path)
        val revoke = server.takeRequest()
        assertEquals("DELETE", revoke.method)
        assertEquals("/api/auth/devices/d2", revoke.path)
        val mint = server.takeRequest()
        assertEquals("POST", mint.method)
        assertEquals("/api/auth/pairing-codes", mint.path)
    }

    @Test
    fun gitActionBodies() {
        val stage = ZloApiClient.gitActionBody(ThreadGitAction.Stage(listOf("a.kt", "b.kt")))
        assertEquals("stage", stage["action"]!!.jsonPrimitive.content)
        assertEquals(2, stage["paths"]!!.jsonArray.size)
        assertEquals("undo_turn", ZloApiClient.gitActionBody(ThreadGitAction.UndoTurn)["action"]!!.jsonPrimitive.content)
        assertEquals("a.kt", ZloApiClient.gitActionBody(ThreadGitAction.Discard("a.kt"))["path"]!!.jsonPrimitive.content)
    }

    @Test
    fun createProfileThreadSendsOnlyClientActionIdInBody() = runBlocking {
        server.enqueue(json("""{"thread_id":"th-new","profile_id":"zlo-mobile"}"""))
        val created = api.createProfileThread(target, "zlo-mobile", "cai-create-1")
        assertEquals("th-new", created.threadId)
        assertEquals("zlo-mobile", created.profileId)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/webchat/v2/profiles/zlo-mobile/threads", req.path)
        val body = req.jsonBody()
        assertEquals("cai-create-1", body["client_action_id"]!!.jsonPrimitive.content)
        // ProfileThreadBody uses #[serde(deny_unknown_fields)] — profile_id must NOT be in the body.
        assertFalse(body.containsKey("profile_id"))
    }

    @Test
    fun agentRequestNormalizesEnvironmentLinkFieldsAndHonorsRequestedAccess() = runBlocking {
        server.enqueue(
            json(
                """{"requests":[{"request_id":"req-link-1","kind":"environment_link","thread_id":"th-1",
                "reason":"Link Verpin cloud","environment_id":"env-verpin","access":"read_only","status":"pending"}]}""",
            ),
        )
        server.enqueue(json("""{"ok":true}"""))
        val requests = api.agentRequests(target)
        val reqItem = requests.single()
        assertEquals("req-link-1", reqItem.id)
        assertEquals("env-verpin", reqItem.environmentId)
        assertEquals("read_only", reqItem.access)

        api.answerAgentRequest(target, reqItem.id, reqItem.kind, reqItem.environmentId, approve = true, request = reqItem)
        server.takeRequest()
        val answer = server.takeRequest().jsonBody()
        assertEquals("link", answer["action"]!!.jsonPrimitive.content)
        assertEquals("env-verpin", answer["environment_id"]!!.jsonPrimitive.content)
        assertEquals("read_only", answer["access"]!!.jsonPrimitive.content)
    }

    companion object {
        const val DESCRIPTOR =
            """{"environment_id":"0f6c2d0e-3b0a-4a51-9b7e-6b1c8f1f2a10","label":"Studio","server_version":"0.41.0","protocol_version":1,"pairing":["one_time_code","tailnet_identity"],"tailnet_url":"https://studio.tailabc123.ts.net","future_field":{"x":1}}"""
        const val PAIRED =
            """{"environment_id":"0f6c2d0e-3b0a-4a51-9b7e-6b1c8f1f2a10","device_id":"0123456789abcdef","token":"icd_0123_s3cr3t"}"""
        const val INBOX =
            """{"rows":[{"thread_id":"th-1","title":"Needs me","profile_id":"dev","state":"working","status":"needs_input","last_activity_at":5},
            {"thread_id":"th-2","profile_id":"dev","state":"inbox","status":"some_future_status","parent_thread_id":"th-0"}],
            "profiles":[{"profile_id":"dev","display_name":"Dev","section":"Dev"}]}"""
    }
}
