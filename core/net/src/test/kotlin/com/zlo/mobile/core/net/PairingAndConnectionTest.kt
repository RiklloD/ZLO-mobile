package com.zlo.mobile.core.net

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.PairClient
import com.zlo.mobile.core.model.RouteKind
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.SavedRoute
import com.zlo.mobile.core.model.ZloError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

/** Reversible stand-in for the Keystore cipher (the real one needs a device). */
internal class FakeCipher : TokenCipher {
    override fun encrypt(plaintext: String, associatedData: String) =
        Base64.getEncoder().encodeToString("$associatedData|${plaintext.reversed()}".toByteArray())

    override fun decrypt(encoded: String, associatedData: String): String {
        val (aad, body) = String(Base64.getDecoder().decode(encoded)).split("|", limit = 2)
        require(aad == associatedData) { "AAD mismatch" }
        return body.reversed()
    }
}

class PairingAndConnectionTest {
    private lateinit var server: MockWebServer
    private lateinit var dir: File
    private lateinit var dsScope: CoroutineScope
    private lateinit var store: DataStoreConnectionStore
    private lateinit var api: ZloApiClient
    private lateinit var active: ActiveConnection
    private lateinit var pairing: RealPairingService

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        dir = Files.createTempDirectory("zlo-net-test").toFile()
        dsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val prefs = PreferenceDataStoreFactory.create(scope = dsScope) { File(dir, "test.preferences_pb") }
        store = DataStoreConnectionStore(prefs, SecureTokenStore(prefs, FakeCipher()), null)
        api = ZloApiClient(ZloHttp.baseClient(store::confirmedInsecureHosts))
        active = ActiveConnection(store, api)
        pairing = RealPairingService(api, store, active)
    }

    @After
    fun tearDown() {
        server.shutdown()
        dsScope.cancel()
        dir.deleteRecursively()
    }

    private val origin get() = server.url("/").toString().trimEnd('/')

    private fun json(body: String, code: Int = 200) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test
    fun pairWithCodeVerifiesDescriptorAndBuildsRoutes() = runBlocking {
        server.enqueue(json(ZloApiClientTest.DESCRIPTOR))
        server.enqueue(json(ZloApiClientTest.PAIRED))
        val (env, token) = pairing.pairWithCode(origin, "7kq2 m9xd 4tra", PairClient("Pixel")).getOrThrow()
        assertEquals("icd_0123_s3cr3t", token)
        assertEquals("0f6c2d0e-3b0a-4a51-9b7e-6b1c8f1f2a10", env.environmentId)
        assertEquals("0123456789abcdef", env.deviceId)
        assertEquals(
            listOf(
                SavedRoute(RouteKind.TAILNET, "https://studio.tailabc123.ts.net"),
                SavedRoute(RouteKind.LOCAL_DEV, origin),
            ),
            env.routes,
        )
        assertFalse(env.allowInsecureLocal)
        server.takeRequest()
        assertTrue(server.takeRequest().body.readUtf8().contains("\"code\":\"7KQ2-M9XD-4TRA\""))
    }

    @Test
    fun pairingRefusesATokenForADifferentMachine() = runBlocking {
        server.enqueue(json(ZloApiClientTest.DESCRIPTOR))
        server.enqueue(json("""{"environment_id":"someone-else","device_id":"d","token":"t"}"""))
        val e = pairing.pairWithCode(origin, "7KQ2-M9XD-4TRA", PairClient("Pixel")).exceptionOrNull()
        assertTrue("got $e", e is ZloError.DifferentMachine)
    }

    @Test
    fun pairingRefusesAnIncompatibleProtocol() = runBlocking {
        server.enqueue(json(ZloApiClientTest.DESCRIPTOR.replace("\"protocol_version\":1", "\"protocol_version\":2")))
        val e = pairing.probeDescriptor(origin).exceptionOrNull()
        assertTrue("got $e", e is ZloError.ProtocolMismatch)
        assertEquals(2, (e as ZloError.ProtocolMismatch).found)
    }

    @Test
    fun badCodeIsRejectedBeforeAnyNetworkCall() = runBlocking {
        val e = pairing.pairWithCode(origin, "short", PairClient("Pixel")).exceptionOrNull()
        assertTrue(e is ZloError.Refused)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun legacyTokenIsVerifiedAgainstSession() = runBlocking {
        server.enqueue(json(ZloApiClientTest.DESCRIPTOR))
        server.enqueue(json("""{"tenant_id":"t","user_id":"u"}"""))
        val (env, token) = pairing.pairWithLegacyToken(origin, " master-token ").getOrThrow()
        assertTrue(env.legacyToken)
        assertEquals("master-token", token)
        server.takeRequest()
        assertEquals("Bearer master-token", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun tokensAreStoredEncryptedAndEnvironmentsPersist() = runBlocking {
        val env = SavedEnvironment("env-1", "Studio", listOf(SavedRoute(RouteKind.LOCAL_DEV, origin)))
        store.saveEnvironment(env, "icd_secret")
        assertEquals("icd_secret", store.getToken("env-1"))
        assertEquals("env-1", store.activeEnvironmentId.value)
        val raw = File(dir, "test.preferences_pb").readBytes().toString(Charsets.ISO_8859_1)
        assertFalse("token must not be stored in clear", raw.contains("icd_secret"))
        store.removeEnvironment("env-1")
        assertNull(store.getToken("env-1"))
        assertNull(store.activeEnvironmentId.value)
        assertTrue(store.environments.value.isEmpty())
    }

    @Test
    fun activeConnectionVerifiesEnvironmentIdBeforeSendingToken() = runBlocking {
        val env = SavedEnvironment("expected-env", "Studio", listOf(SavedRoute(RouteKind.LOCAL_DEV, origin)))
        store.saveEnvironment(env, "icd_secret")
        server.enqueue(json(ZloApiClientTest.DESCRIPTOR)) // answers as a different environment id
        val result = active.call { api.session(it.target) }
        assertTrue("got ${result.exceptionOrNull()}", result.exceptionOrNull() is ZloError.DifferentMachine)
        assertEquals(1, server.requestCount) // the token-bearing /session call never happened
        assertTrue(store.connectionStatus.value is ConnectionStatus.Error)
    }

    @Test
    fun activeConnectionGoesLiveAndCachesInbox() = runBlocking {
        val envId = "0f6c2d0e-3b0a-4a51-9b7e-6b1c8f1f2a10"
        store.saveEnvironment(SavedEnvironment(envId, "Studio", listOf(SavedRoute(RouteKind.LOCAL_DEV, origin))), "icd_secret")
        server.enqueue(json(ZloApiClientTest.DESCRIPTOR))
        server.enqueue(json(ZloApiClientTest.INBOX))
        val cache = LocalInboxCache(dir)
        val inbox = active.call { r ->
            val read = api.inboxIfChanged(r.target, null)!!
            cache.writeRaw(envId, read.raw)
            read.inbox
        }.getOrThrow()
        assertEquals(2, inbox.rows.size)
        val live = store.connectionStatus.value as ConnectionStatus.Live
        assertEquals(origin, live.activeRouteUrl)
        assertEquals("0.41.0", store.environments.value.single().serverVersion)
        assertEquals(inbox, cache.read(envId))
        assertEquals("Bearer icd_secret", server.let { it.takeRequest(); it.takeRequest() }.getHeader("Authorization"))
        assertEquals(InboxListResponse(), cache.read("missing") ?: InboxListResponse())
    }

    /** A route that never answers must not hold up one that does: routes are raced. */
    @Test
    fun deadFirstRouteDoesNotDelayTheLiveOne() = runBlocking {
        val envId = "0f6c2d0e-3b0a-4a51-9b7e-6b1c8f1f2a10"
        // Accepts the connection, never answers: the probe sits until its timeout.
        val silent = java.net.ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress())
        try {
            val dead = "http://127.0.0.1:${silent.localPort}"
            store.saveEnvironment(
                SavedEnvironment(
                    envId,
                    "Studio",
                    listOf(SavedRoute(RouteKind.TAILNET, dead), SavedRoute(RouteKind.LOCAL_DEV, origin)),
                ),
                "icd_secret",
            )
            server.enqueue(json(ZloApiClientTest.DESCRIPTOR))
            val started = System.nanoTime()
            val resolved = active.resolve()
            val tookMs = (System.nanoTime() - started) / 1_000_000
            assertEquals(origin, resolved.target.baseUrl)
            assertTrue("resolve waited on the dead route: ${tookMs}ms", tookMs < 2_000)
        } finally {
            silent.close()
        }
    }

    @Test
    fun unauthorizedFlipsStatusToAuthError() = runBlocking {
        val envId = "0f6c2d0e-3b0a-4a51-9b7e-6b1c8f1f2a10"
        store.saveEnvironment(SavedEnvironment(envId, "Studio", listOf(SavedRoute(RouteKind.LOCAL_DEV, origin))), "revoked")
        server.enqueue(json(ZloApiClientTest.DESCRIPTOR))
        server.enqueue(MockResponse().setResponseCode(401))
        val e = active.call { api.inbox(it.target) }.exceptionOrNull()
        assertTrue(e is ZloError.Unauthorized)
        assertTrue(store.connectionStatus.value is ConnectionStatus.AuthError)
    }

    @Test
    fun pairingCodeNormalization() {
        assertEquals("7KQ2-M9XD-4TRA", RealPairingService.normalizePairingCode("7kq2m9xd4tra"))
        assertEquals("7KQ2-M9XD-4TRA", RealPairingService.normalizePairingCode("7KQ2 M9XD 4TRA"))
        assertNull(RealPairingService.normalizePairingCode("7KQ2-M9XD-4TR"))
        assertNull(RealPairingService.normalizePairingCode("7KQ2-M9XD-4TRAX"))
        assertNull(RealPairingService.normalizePairingCode("IIII-OOOO-UUUU")) // not Crockford
    }
}
