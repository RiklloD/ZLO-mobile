package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.ZloError
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class TransportSecurityTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    /** Terminal interceptor: answers 200 without touching the network, so blocked/allowed is all we observe. */
    private val stubNetwork = Interceptor { chain ->
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("{}".toResponseBody())
            .build()
    }

    private fun stubClient(confirmed: Set<String> = emptySet()) = OkHttpClient.Builder()
        .addInterceptor(CleartextAllowlistInterceptor { confirmed })
        .addInterceptor(stubNetwork)
        .build()

    private fun fetch(client: OkHttpClient, url: String): Result<Int> = runCatching {
        client.newCall(Request.Builder().url(url).build()).execute().use { it.code }
    }

    private fun assertBlocked(result: Result<Int>, host: String) {
        val error = result.exceptionOrNull()
        assertTrue("expected ZloTransportException, got $error", error is ZloTransportException)
        val zlo = (error as ZloTransportException).error
        assertTrue("expected CleartextBlocked, got $zlo", zlo is ZloError.CleartextBlocked)
        assertEquals(host, (zlo as ZloError.CleartextBlocked).host)
    }

    @Test
    fun httpsIsAllowedToAnyHost() {
        val client = stubClient()
        assertEquals(200, fetch(client, "https://example.com/api").getOrThrow())
        assertEquals(200, fetch(client, "https://studio.tail1234.ts.net:8443/x").getOrThrow())
        assertEquals(200, fetch(client, "https://8.8.8.8/").getOrThrow())
    }

    @Test
    fun cleartextIsAllowedToLoopbackEmulatorAndTailnetCgnat() {
        val client = stubClient()
        listOf(
            "http://127.0.0.1:3000/",
            "http://localhost:3000/",
            "http://[::1]:3000/",
            "http://10.0.2.2:3000/",
            "http://100.64.0.1:3002/",
            "http://100.101.2.3:3002/",
            "http://100.127.255.254:3002/",
        ).forEach { url -> assertEquals(url, 200, fetch(client, url).getOrThrow()) }
    }

    @Test
    fun cleartextToPublicOrLanHostsIsBlocked() {
        val client = stubClient()
        assertBlocked(fetch(client, "http://8.8.8.8/"), "8.8.8.8")
        assertBlocked(fetch(client, "http://192.168.1.1:3000/"), "192.168.1.1")
        assertBlocked(fetch(client, "http://100.63.255.255/"), "100.63.255.255")
        assertBlocked(fetch(client, "http://100.128.0.1/"), "100.128.0.1")
        assertBlocked(fetch(client, "http://studio.tail1234.ts.net:3000/"), "studio.tail1234.ts.net")
    }

    @Test
    fun cleartextIsAllowedOnlyToExplicitlyConfirmedHosts() {
        val client = stubClient(confirmed = setOf("192.168.1.1"))
        assertEquals(200, fetch(client, "http://192.168.1.1:3000/").getOrThrow())
        assertBlocked(fetch(client, "http://192.168.1.2:3000/"), "192.168.1.2")
        assertBlocked(fetch(client, "http://8.8.8.8/"), "8.8.8.8")
    }

    @Test
    fun credentialsInQueryStringsAreRefused() {
        val result = fetch(stubClient(), "https://example.com/events?token=secret")
        val error = (result.exceptionOrNull() as? ZloTransportException)?.error
        assertTrue(error is ZloError.Refused)
        assertEquals("token_in_url", (error as ZloError.Refused).code)
    }

    @Test
    fun realLoopbackRequestPassesThroughBaseClient() {
        server.enqueue(MockResponse().setBody("ok"))
        val client = ZloHttp.baseClient { emptySet() }
        val code = client.newCall(Request.Builder().url(server.url("/ping")).build()).execute().use { it.code }
        assertEquals(200, code)
        assertTrue(server.takeRequest().getHeader("User-Agent")!!.startsWith("ZLO-Mobile-Android"))
    }

    @Test
    fun hostClassification() {
        assertTrue(TransportRules.isTailnetAddress("100.64.0.0"))
        assertTrue(TransportRules.isTailnetAddress("100.127.255.255"))
        assertFalse(TransportRules.isTailnetAddress("100.128.0.0"))
        assertFalse(TransportRules.isTailnetAddress("10.64.0.1"))
        assertFalse(TransportRules.isTailnetAddress("100.64.0"))
        assertTrue(TransportRules.isLoopbackOrEmulator("127.0.0.5"))
        assertTrue(TransportRules.isLoopbackOrEmulator("LOCALHOST"))
        assertFalse(TransportRules.isLoopbackOrEmulator("192.168.0.1"))
        assertEquals("https://box.ts.net:8443", TransportRules.normalizeOrigin("HTTPS://Box.ts.net:8443/pair#code=x"))
        assertEquals("https://box.ts.net", TransportRules.normalizeOrigin("https://box.ts.net:443/"))
        assertEquals("http://127.0.0.1:3000", TransportRules.normalizeOrigin(" http://127.0.0.1:3000 "))
        assertNull(TransportRules.normalizeOrigin("ftp://box"))
        assertNull(TransportRules.normalizeOrigin("https://user@box.ts.net"))
        assertNull(TransportRules.normalizeOrigin("box.ts.net"))
    }

    // ------------------------------------------------------------------ redirects

    @Test
    fun crossOriginRedirectIsRefusedAndNeverReachesTheOtherHost() {
        val other = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/steal").toString()))
            other.enqueue(MockResponse().setBody("gotcha"))
            val client = ZloHttp.baseClient { emptySet() }
            val request = Request.Builder().url(server.url("/api/webchat/v2/session"))
                .header("Authorization", "Bearer secret-token").build()
            try {
                client.newCall(request).execute().close()
                fail("redirect should have been refused")
            } catch (e: ZloTransportException) {
                assertTrue(e.error is ZloError.Refused)
                assertEquals("unsafe_redirect", (e.error as ZloError.Refused).code)
            }
            assertEquals(1, server.requestCount)
            assertEquals(0, other.requestCount)
        } finally {
            other.shutdown()
        }
    }

    @Test
    fun sameOriginRedirectIsFollowedKeepingHeaders() {
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/api/next"))
        server.enqueue(MockResponse().setBody("{}"))
        val client = ZloHttp.baseClient { emptySet() }
        val request = Request.Builder().url(server.url("/api/start"))
            .header("Authorization", "Bearer t").build()
        val code = client.newCall(request).execute().use { it.code }
        assertEquals(200, code)
        server.takeRequest()
        val second = server.takeRequest()
        assertEquals("/api/next", second.path)
        assertEquals("Bearer t", second.getHeader("Authorization"))
    }

    @Test
    fun httpsToHttpDowngradeIsNotSafe() {
        val from = "https://studio.tail1234.ts.net/api/auth/pair".toHttpUrl()
        assertFalse(SameOriginRedirectInterceptor.isSafeRedirect(from, "http://studio.tail1234.ts.net/api/auth/pair".toHttpUrl()))
        assertFalse(SameOriginRedirectInterceptor.isSafeRedirect(from, "https://evil.example/api/auth/pair".toHttpUrl()))
        assertFalse(SameOriginRedirectInterceptor.isSafeRedirect(from, "https://studio.tail1234.ts.net:8443/x".toHttpUrl()))
        assertTrue(SameOriginRedirectInterceptor.isSafeRedirect(from, "https://STUDIO.tail1234.ts.net/other".toHttpUrl()))
    }

    @Test
    fun downgradeRedirectIsRefusedByTheInterceptor() {
        // A stub "HTTPS origin" answering with a redirect down to cleartext on the same host.
        val redirecting = Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(301)
                .message("Moved")
                .header("Location", "http://studio.tail1234.ts.net/api/auth/pair")
                .body("".toResponseBody())
                .build()
        }
        val client = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor(SameOriginRedirectInterceptor())
            .addInterceptor(redirecting)
            .build()
        val result = runCatching {
            client.newCall(Request.Builder().url("https://studio.tail1234.ts.net/api/auth/pair").build()).execute()
        }
        val error = (result.exceptionOrNull() as? ZloTransportException)?.error
        assertTrue("expected refusal, got ${result.exceptionOrNull()}", error is ZloError.Refused)
    }
}
