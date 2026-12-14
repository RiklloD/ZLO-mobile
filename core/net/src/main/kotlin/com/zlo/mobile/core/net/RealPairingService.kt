package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.DeviceRecord
import com.zlo.mobile.core.model.EnvironmentDescriptor
import com.zlo.mobile.core.model.PairClient
import com.zlo.mobile.core.model.PairedDevice
import com.zlo.mobile.core.model.PairingCodeIssued
import com.zlo.mobile.core.model.PairingService
import com.zlo.mobile.core.model.RouteKind
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.SavedRoute
import com.zlo.mobile.core.model.ZLO_PROTOCOL_VERSION
import com.zlo.mobile.core.model.ZloError
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.coroutines.cancellation.CancellationException

/**
 * Optional capability of the real [PairingService]: lets the Connect screen record that
 * the person explicitly allowed plain HTTP to one host (e.g. a LAN dev box) before pairing.
 */
interface InsecureHostConfirmation {
    fun allowInsecureHostForPairing(host: String)
}

/**
 * Pairing flows over wire contract v1. Each reads the descriptor first (wrong machine or
 * protocol is refused before a code is spent), then redeems and re-checks that the token
 * belongs to the same `environment_id`. Returns the environment to save plus its token;
 * the caller persists via `ConnectionStore.saveEnvironment`.
 */
class RealPairingService(
    private val api: ZloApiClient,
    private val store: DataStoreConnectionStore,
    private val connection: ActiveConnection,
    private val now: () -> Long = { System.currentTimeMillis() },
) : PairingService, InsecureHostConfirmation, SmartPairingCapable {

    override fun allowInsecureHostForPairing(host: String) = store.allowInsecureHostForPairing(host)

    override suspend fun probeDescriptor(origin: String): Result<EnvironmentDescriptor> = attempt(origin) {
        descriptor(it)
    }

    override suspend fun discoverHost(origin: String, hasExplicitPort: Boolean): Result<DiscoveredHost> {
        val normalized = TransportRules.normalizeOrigin(origin)
            ?: return Result.failure(ZloError.Refused("bad_address", "Enter the computer's address, like https://name.tailnet.ts.net"))
        val candidates = PortProber.candidateOrigins(normalized, hasExplicitPort)
        if (candidates.size <= 1) {
            return attempt(normalized) { o -> DiscoveredHost(o, descriptor(o)) }
        }
        return try {
            coroutineScope {
                val indexed = candidates.mapIndexed { idx, candidate ->
                    async {
                        idx to runCatching {
                            val d = api.fetchDescriptor(candidate, timeoutMillis = 4_000L)
                            if (d.protocolVersion != ZLO_PROTOCOL_VERSION) {
                                throw ZloError.ProtocolMismatch(ZLO_PROTOCOL_VERSION, d.protocolVersion)
                            }
                            DiscoveredHost(candidate, d)
                        }
                    }
                }.awaitAll()

                // Prefer the earliest valid ZLO response in candidate order (443 first, then 8443, 8444, ...).
                val winner = indexed.sortedBy { it.first }
                    .firstNotNullOfOrNull { it.second.getOrNull() }
                if (winner != null) {
                    return@coroutineScope Result.success(winner)
                }

                // If any candidate spoke ZLO with an incompatible protocol or blocked cleartext, surface that.
                val errors = indexed.mapNotNull { it.second.exceptionOrNull() }
                val priority = errors.firstOrNull { it is ZloError.ProtocolMismatch || it is ZloError.CleartextBlocked }
                    ?: errors.firstOrNull()
                    ?: ZloError.Unreachable(TransportRules.hostOf(normalized))
                val mapped = when (priority) {
                    is ZloError.NotFound, is ZloError.Decode -> ZloError.UnsupportedFeature(
                        "No ZLO answered on ${TransportRules.hostOf(normalized)} (checked ports 443, 8443, 8444, 9443, 10000). " +
                            "Turn on Tailscale access in ZLO Settings → Computers, or specify a custom port.",
                    )
                    is ZloError -> priority
                    else -> ZloErrors.from(priority, TransportRules.hostOf(normalized))
                }
                Result.failure(mapped)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e as? ZloError ?: ZloErrors.from(e, TransportRules.hostOf(normalized)))
        }
    }

    override suspend fun addOrPrioritizeRoute(environmentId: String, newOrigin: String): Result<Unit> {
        val normalized = TransportRules.normalizeOrigin(newOrigin)
            ?: return Result.failure(ZloError.Refused("bad_address", "Invalid address or port."))
        return try {
            val env = store.environments.value.firstOrNull { it.environmentId == environmentId }
                ?: return Result.failure(ZloError.NotFound("Saved computer not found."))
            val d = descriptor(normalized)
            if (d.environmentId != environmentId) {
                return Result.failure(ZloError.DifferentMachine(env.label, d.label.ifBlank { d.environmentId }))
            }
            val merged = mergeRoutes(env.routes, normalized, d)
            store.updateEnvironment(environmentId) {
                it.copy(
                    label = d.label.ifBlank { it.label },
                    routes = merged,
                    serverVersion = d.serverVersion.ifBlank { it.serverVersion },
                    lastConnectedAt = now(),
                )
            }
            connection.invalidate()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e as? ZloError ?: ZloErrors.from(e, TransportRules.hostOf(normalized)))
        }
    }

    override suspend fun pairByTailnet(origin: String, client: PairClient): Result<Pair<SavedEnvironment, String>> =
        attempt(origin) { o ->
            val d = descriptor(o)
            finish(o, d, api.pairByTailnet(o, client).let(::checkToken))
        }

    override suspend fun pairWithCode(origin: String, code: String, client: PairClient): Result<Pair<SavedEnvironment, String>> =
        attempt(origin) { o ->
            val normalized = normalizePairingCode(code)
                ?: throw ZloError.Refused("invalid_code", "A pairing code has 12 letters and digits, like 7KQ2-M9XD-4TRA.")
            val d = descriptor(o)
            finish(o, d, api.redeemPairingCode(o, normalized, client).let(::checkToken))
        }

    override suspend fun pairWithLegacyToken(origin: String, token: String): Result<Pair<SavedEnvironment, String>> =
        attempt(origin) { o ->
            val d = descriptor(o)
            try {
                api.session(ApiTarget(o, token.trim()))
            } catch (e: ZloError.Unauthorized) {
                throw ZloError.Unauthorized("That computer turned the token down. Make a pairing code there instead.")
            }
            environmentFor(o, d, deviceId = null, legacy = true) to token.trim()
        }

    override suspend fun listDevices(): Result<List<DeviceRecord>> = connection.call { r ->
        val devices = api.devices(r.target).filter { it.revokedAt == null }
        val myId = r.environment.deviceId
        devices.map { if (!it.current && myId != null && it.deviceId == myId) it.copy(current = true) else it }
    }

    override suspend fun revokeDevice(deviceId: String): Result<Unit> = connection.call { r ->
        api.revokeDevice(r.target, deviceId)
    }

    override suspend fun mintPairingCode(): Result<PairingCodeIssued> = connection.call { r ->
        api.mintPairingCode(r.target)
    }

    // ------------------------------------------------------------------

    private suspend fun descriptor(origin: String): EnvironmentDescriptor {
        val d = try {
            api.fetchDescriptor(origin)
        } catch (e: ZloError.NotFound) {
            throw ZloError.UnsupportedFeature(
                "No ZLO answers at ${TransportRules.hostOf(origin)}, or it needs an update before this app can pair.",
            )
        } catch (e: ZloError.Decode) {
            throw ZloError.UnsupportedFeature("${TransportRules.hostOf(origin)} did not answer like a ZLO server.")
        }
        if (d.protocolVersion != ZLO_PROTOCOL_VERSION) throw ZloError.ProtocolMismatch(ZLO_PROTOCOL_VERSION, d.protocolVersion)
        return d
    }

    private fun checkToken(p: PairedDevice): PairedDevice {
        if (p.token.isBlank()) throw ZloError.Decode("Pairing answered without a device token.")
        return p
    }

    private fun finish(origin: String, d: EnvironmentDescriptor, paired: PairedDevice): Pair<SavedEnvironment, String> {
        if (paired.environmentId != d.environmentId) {
            throw ZloError.DifferentMachine(d.label, paired.environmentId)
        }
        return environmentFor(origin, d, paired.deviceId, legacy = false) to paired.token
    }

    private fun environmentFor(origin: String, d: EnvironmentDescriptor, deviceId: String?, legacy: Boolean): SavedEnvironment {
        val host = TransportRules.hostOf(origin)
        val insecureConfirmed = origin.startsWith("http://") &&
            !TransportRules.isLoopbackOrEmulator(host) &&
            !TransportRules.isTailnetAddress(host)
        return SavedEnvironment(
            environmentId = d.environmentId,
            label = d.label,
            routes = routesFor(origin, d),
            deviceId = deviceId,
            legacyToken = legacy,
            serverVersion = d.serverVersion.ifBlank { null },
            lastConnectedAt = now(),
            allowInsecureLocal = insecureConfirmed,
        )
    }

    private suspend fun <T> attempt(rawOrigin: String, block: suspend (String) -> T): Result<T> {
        val origin = TransportRules.normalizeOrigin(rawOrigin)
            ?: return Result.failure(ZloError.Refused("bad_address", "Enter the computer's address, like https://name.tailnet.ts.net"))
        return try {
            Result.success(block(origin))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e as? ZloError ?: ZloErrors.from(e, TransportRules.hostOf(origin)))
        }
    }

    companion object {
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val CODE_LEN = 12

        /** Any case, with or without dashes/spaces → `XXXX-XXXX-XXXX` (Crockford alphabet), else null. */
        fun normalizePairingCode(raw: String): String? {
            val out = StringBuilder()
            for (ch in raw) {
                if (ch == '-' || ch == ' ') continue
                val up = ch.uppercaseChar()
                if (up !in ALPHABET) return null
                if (out.length == CODE_LEN) return null
                out.append(up)
            }
            if (out.length != CODE_LEN) return null
            return out.chunked(4).joinToString("-")
        }

        /**
         * The paired routes in priority order:
         * 1. Descriptor's `tailnet_url` (HTTPS over Tailscale, including any custom port like `:8443`)
         * 2. The exact `origin` just probed/paired
         * 3. Additional private/tailnet `addresses` advertised by the backend (e.g. `http://100.x.y.z:3002`)
         */
        fun routesFor(origin: String, d: EnvironmentDescriptor): List<SavedRoute> {
            val routes = mutableListOf<SavedRoute>()
            fun addUnique(rawUrl: String?, forceKind: RouteKind? = null) {
                val norm = rawUrl?.let(TransportRules::normalizeOrigin) ?: return
                if (routes.none { it.url == norm }) {
                    routes += SavedRoute(forceKind ?: kindOf(norm), norm)
                }
            }
            d.tailnetUrl?.let(TransportRules::normalizeOrigin)?.takeIf { it.startsWith("https://") }?.let {
                addUnique(it, RouteKind.TAILNET)
            }
            addUnique(origin)
            d.addresses.forEach { addUnique(it) }
            return routes
        }

        /** Merges newly learned descriptor routes with previously saved ones, putting the active route first. */
        fun mergeRoutes(
            existing: List<SavedRoute>,
            activeOrigin: String,
            d: EnvironmentDescriptor,
        ): List<SavedRoute> {
            val fresh = routesFor(activeOrigin, d).toMutableList()
            for (route in existing) {
                if (fresh.none { it.url == route.url }) {
                    fresh += route
                }
            }
            // Keep HTTPS Tailnet routes first, with the currently working origin prioritized within its kind.
            return fresh.sortedWith(
                compareBy<SavedRoute>(
                    { it.kind.ordinal },
                    { if (it.url.startsWith("https://")) 0 else 1 },
                    { if (it.url == activeOrigin) 0 else 1 },
                ),
            )
        }

        fun kindOf(origin: String): RouteKind {
            val host = TransportRules.hostOf(origin).lowercase()
            return when {
                host.endsWith(".ts.net") || TransportRules.isTailnetAddress(host) -> RouteKind.TAILNET
                TransportRules.isLoopbackOrEmulator(host) -> RouteKind.LOCAL_DEV
                else -> RouteKind.DIRECT
            }
        }
    }
}
