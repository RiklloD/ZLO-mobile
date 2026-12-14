package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.ZLO_PROTOCOL_VERSION
import com.zlo.mobile.core.model.ZloError
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    private val store: DataStoreConnectionStore,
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
        var lastError: ZloError = ZloError.Unreachable(env.label)
        val tried = mutableSetOf<String>()
        for (route in env.routes.sortedBy { it.kind.ordinal }) {
            tried += route.url
            val matched = tryRoute(env, route.url, token) { lastError = it }
            if (matched != null) return matched
        }
        // If every saved route failed (e.g. ZLO moved from :443 to :8443 on Tailscale),
        // probe common alternate ports on the same host(s) in parallel, strictly requiring
        // matching `environment_id` before any token is ever sent.
        val fallbackCandidates = PortProber.fallbackOriginsForSaved(env.routes).filterNot { it in tried }
        if (fallbackCandidates.isNotEmpty()) {
            val found = probeFirstMatchingEnvironment(env, fallbackCandidates, token)
            if (found != null) return found
        }
        store.setStatus(ConnectionStatus.Error(env, lastError.message))
        throw lastError
    }

    private suspend fun tryRoute(
        env: SavedEnvironment,
        routeUrl: String,
        token: String,
        onError: (ZloError) -> Unit,
    ): Resolved? {
        return try {
            val descriptor = api.fetchDescriptor(routeUrl, probeTimeoutMillis)
            if (descriptor.protocolVersion != ZLO_PROTOCOL_VERSION) {
                throw ZloError.ProtocolMismatch(ZLO_PROTOCOL_VERSION, descriptor.protocolVersion)
            }
            if (descriptor.environmentId != env.environmentId) {
                onError(ZloError.DifferentMachine(env.label, descriptor.label.ifBlank { descriptor.environmentId }))
                return null
            }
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
            Resolved(fresh, ApiTarget(routeUrl, token))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ZloError.ProtocolMismatch) {
            store.setStatus(ConnectionStatus.Error(env, e.message))
            throw e
        } catch (e: ZloError) {
            onError(e)
            null
        }
    }

    private suspend fun probeFirstMatchingEnvironment(
        env: SavedEnvironment,
        candidates: List<String>,
        token: String,
    ): Resolved? = coroutineScope {
        val results = candidates.map { url ->
            async {
                runCatching {
                    val d = api.fetchDescriptor(url, probeTimeoutMillis)
                    if (d.protocolVersion == ZLO_PROTOCOL_VERSION && d.environmentId == env.environmentId) {
                        url to d
                    } else {
                        null
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
        val (matchedUrl, descriptor) = results.firstOrNull() ?: return@coroutineScope null
        val mergedRoutes = RealPairingService.mergeRoutes(env.routes, matchedUrl, descriptor)
        store.updateEnvironment(env.environmentId) {
            it.copy(
                label = descriptor.label.ifBlank { it.label },
                routes = mergedRoutes,
                serverVersion = descriptor.serverVersion.ifBlank { it.serverVersion },
                lastConnectedAt = now(),
            )
        }
        val fresh = store.activeEnvironment ?: env.copy(routes = mergedRoutes)
        store.setStatus(ConnectionStatus.Live(fresh, matchedUrl))
        Resolved(fresh, ApiTarget(matchedUrl, token))
    }

    /** Runs [block] on the resolved target, keeping [ConnectionStatus] honest. */
    suspend fun <T> call(block: suspend (Resolved) -> T): Result<T> {
        var env: SavedEnvironment? = null
        return try {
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
