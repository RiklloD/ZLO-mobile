package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.ZLO_PROTOCOL_VERSION
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.model.EnvironmentDescriptor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * Resolves the active environment to one verified route and runs calls against it.
 *
 * On (re)connect every saved route is tried in order (Tailnet HTTPS first): the
 * descriptor must report `protocol_version == 1` and the saved `environment_id`, so
 * a recycled address can never receive this device's token. The session channel
 * (`session_channel_extension_id`) is cached per resolved connection.
 */
class ActiveConnection(
    private val store: SavedConnectionStore,
    private val api: ZloApiClient,
    private val probeTimeoutMillis: Long = 4_000L,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    data class Resolved(
        val environment: SavedEnvironment,
        val target: ApiTarget,
    ) {
        @Volatile var sessionChannelId: String? = null
    }

    private val mutex = Mutex()

    @Volatile private var resolved: Resolved? = null

    fun invalidate() {
        resolved = null
    }

    fun current(): Resolved? = resolved

    suspend fun resolve(): Resolved {
        resolved?.let { cached ->
            if (cached.environment.environmentId == store.activeEnvironmentId.value) return cached
        }
        return mutex.withLock {
            resolved?.takeIf { it.environment.environmentId == store.activeEnvironmentId.value }
                ?: doResolve().also { resolved = it }
        }
    }

    private suspend fun doResolve(): Resolved {
        val env = store.activeEnvironment
            ?: throw ZloError.NotFound("No ZLO computer is paired yet. Add one first.")
        val token = store.getToken(env.environmentId)
            ?: throw ZloError.Unauthorized("No device token is saved for ${env.label}. Pair it again.")
        store.setStatus(ConnectionStatus.Connecting(env.label))
        // Every saved route is asked at once and the first verified answer wins, so an
        // unreachable route (Wi-Fi address off-network, a stale port) no longer costs its
        // whole timeout before the next one is tried.
        val saved = env.routes.sortedBy { it.kind.ordinal }.map { it.url }.distinct()
        val first = race(env, saved)
        first.winner?.let { (url, descriptor) -> return commit(env, url, descriptor, token) }
        first.mismatch?.let { mismatch ->
            store.setStatus(ConnectionStatus.Error(env, mismatch.message))
            throw mismatch
        }
        // If every saved route failed (e.g. ZLO moved from :443 to :8443 on Tailscale),
        // probe common alternate ports on the same host(s) in parallel, strictly requiring
        // matching `environment_id` before any token is ever sent.
        val fallbackCandidates = PortProber.fallbackOriginsForSaved(env.routes).filterNot { it in saved }
        if (fallbackCandidates.isNotEmpty()) {
            race(env, fallbackCandidates).winner?.let { (url, descriptor) ->
                return commit(env, url, descriptor, token)
            }
        }
        val lastError = first.lastError ?: ZloError.Unreachable(env.label)
        store.setStatus(ConnectionStatus.Error(env, lastError.message))
        throw lastError
    }

    private class RaceResult(
        val winner: Pair<String, EnvironmentDescriptor>?,
        val mismatch: ZloError.ProtocolMismatch?,
        val lastError: ZloError?,
    )

    /**
     * Fetches the descriptor of every [urls] concurrently (no token is sent) and returns the
     * first whose protocol and `environment_id` match [env]; the rest are cancelled.
     */
    private suspend fun race(env: SavedEnvironment, urls: List<String>): RaceResult = coroutineScope {
        val winner = CompletableDeferred<Pair<String, EnvironmentDescriptor>?>()
        var mismatch: ZloError.ProtocolMismatch? = null
        var lastError: ZloError? = null
        val errorsLock = Any()
        val probes = urls.map { url ->
            launch {
                try {
                    val descriptor = api.fetchDescriptor(url, probeTimeoutMillis)
                    when {
                        descriptor.protocolVersion != ZLO_PROTOCOL_VERSION -> synchronized(errorsLock) {
                            mismatch = mismatch ?: ZloError.ProtocolMismatch(ZLO_PROTOCOL_VERSION, descriptor.protocolVersion)
                        }
                        descriptor.environmentId != env.environmentId -> synchronized(errorsLock) {
                            lastError = ZloError.DifferentMachine(env.label, descriptor.label.ifBlank { descriptor.environmentId })
                        }
                        else -> winner.complete(url to descriptor)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ZloError) {
                    synchronized(errorsLock) { if (lastError !is ZloError.DifferentMachine) lastError = e }
                } catch (e: Exception) {
                    synchronized(errorsLock) {
                        if (lastError == null) lastError = ZloErrors.from(e, env.label)
                    }
                }
            }
        }
        val allDone = launch { probes.joinAll(); winner.complete(null) }
        val won = winner.await()
        probes.forEach { it.cancel() }
        allDone.cancel()
        synchronized(errorsLock) { RaceResult(won, mismatch, lastError) }
    }

    private suspend fun commit(
        env: SavedEnvironment,
        routeUrl: String,
        descriptor: EnvironmentDescriptor,
        token: String,
    ): Resolved {
        val mergedRoutes = RealPairingService.mergeRoutes(env.routes, routeUrl, descriptor)
        store.updateEnvironment(env.environmentId) {
            it.copy(
                label = descriptor.label.ifBlank { it.label },
                routes = mergedRoutes,
                serverVersion = descriptor.serverVersion.ifBlank { it.serverVersion },
                lastConnectedAt = now(),
            )
        }
        val fresh = store.activeEnvironment ?: env.copy(routes = mergedRoutes)
        store.setStatus(ConnectionStatus.Live(fresh, routeUrl))
        return Resolved(fresh, ApiTarget(routeUrl, token))
    }

    /** Runs [block] on the resolved target, keeping [ConnectionStatus] honest. */
    /** Off the UI thread, wherever it is called from: an answer can be half a megabyte to read. */
    suspend fun <T> call(block: suspend (Resolved) -> T): Result<T> = withContext(Dispatchers.Default) {
        var env: SavedEnvironment? = null
        try {
            val r = resolve()
            env = r.environment
            val value = block(r)
            val status = store.connectionStatus.value
            if (status !is ConnectionStatus.Live) store.setStatus(ConnectionStatus.Live(r.environment, r.target.baseUrl))
            Result.success(value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val error = e as? ZloError ?: ZloErrors.from(e, env?.label ?: "ZLO")
            val e2 = env ?: store.activeEnvironment
            when (error) {
                is ZloError.Unreachable, is ZloError.CleartextBlocked -> {
                    invalidate()
                    store.setStatus(ConnectionStatus.Error(e2, error.message))
                }
                is ZloError.Unauthorized -> if (e2 != null) {
                    invalidate()
                    store.setStatus(ConnectionStatus.AuthError(e2, error.message))
                }
                else -> Unit
            }
            Result.failure(error)
        }
    }

    /** The cached `session_channel_extension_id`, fetching `/session` once per connection. */
    suspend fun sessionChannel(r: Resolved): String {
        r.sessionChannelId?.let { return it }
        val session = api.session(r.target)
        val channel = session.sessionChannelExtensionId?.takeIf { it.isNotBlank() }
            ?: throw ZloError.UnsupportedFeature("This ZLO server has no session channel for sending messages.")
        r.sessionChannelId = channel
        return channel
    }
}
