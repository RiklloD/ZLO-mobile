package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.EnvironmentDescriptor
import com.zlo.mobile.core.model.SavedRoute

/**
 * Generates ordered candidate origins when a user enters a Tailscale hostname or IP
 * without specifying an explicit port, or when a saved computer changed ports.
 */
object PortProber {
    /** Common Tailscale Serve HTTPS ports (443 default, plus 8443/8444/9443/10000/3443 when 443 is busy). */
    val TAILNET_HTTPS_PORTS: List<Int> = listOf(443, 8443, 8444, 9443, 10000, 3443)

    /** Common ZLO HTTP listener ports on loopback or private tailnet IPs (`100.64.0.0/10`). */
    val PRIVATE_HTTP_PORTS: List<Int> = listOf(3000, 3001, 3002)

    /**
     * Candidate origins to probe for a user-supplied normalized [origin].
     * When [hasExplicitPort] is true, returns only `[origin]` so explicit user intent is respected.
     */
    fun candidateOrigins(origin: String, hasExplicitPort: Boolean): List<String> {
        val normalized = TransportRules.normalizeOrigin(origin) ?: return emptyList()
        if (hasExplicitPort) return listOf(normalized)

        val host = TransportRules.hostOf(normalized).lowercase()
        val formattedHost = if (host.contains(':')) "[$host]" else host
        val out = linkedSetOf(normalized)

        when {
            host.endsWith(".ts.net") -> {
                TAILNET_HTTPS_PORTS.forEach { port ->
                    out += if (port == 443) "https://$formattedHost" else "https://$formattedHost:$port"
                }
            }
            TransportRules.isTailnetAddress(host) || TransportRules.isLoopbackOrEmulator(host) -> {
                PRIVATE_HTTP_PORTS.forEach { port -> out += "http://$formattedHost:$port" }
                out += "https://$formattedHost:8443"
                out += "https://$formattedHost"
            }
            normalized.startsWith("https://") -> {
                out += "https://$formattedHost:8443"
                out += "https://$formattedHost:10000"
            }
            else -> {
                out += "http://$formattedHost:3000"
                out += "https://$formattedHost:8443"
            }
        }
        return out.toList()
    }

    /** Alternate Tailscale/private ports to probe when all saved routes for a computer fail. */
    fun fallbackOriginsForSaved(routes: List<SavedRoute>): List<String> {
        val out = linkedSetOf<String>()
        for (route in routes) {
            val host = TransportRules.hostOf(route.url).lowercase()
            val formattedHost = if (host.contains(':')) "[$host]" else host
            when {
                host.endsWith(".ts.net") -> {
                    TAILNET_HTTPS_PORTS.forEach { port ->
                        out += if (port == 443) "https://$formattedHost" else "https://$formattedHost:$port"
                    }
                }
                TransportRules.isTailnetAddress(host) -> {
                    PRIVATE_HTTP_PORTS.forEach { port -> out += "http://$formattedHost:$port" }
                    out += "https://$formattedHost:8443"
                }
            }
        }
        return out.toList()
    }
}

/** Result of smart multi-port discovery: the exact origin that answered + its descriptor. */
data class DiscoveredHost(
    val origin: String,
    val descriptor: EnvironmentDescriptor,
)

/** Optional capability of [RealPairingService] for parallel multi-port discovery & route updates. */
interface SmartPairingCapable {
    suspend fun discoverHost(origin: String, hasExplicitPort: Boolean): Result<DiscoveredHost>
    suspend fun addOrPrioritizeRoute(environmentId: String, newOrigin: String): Result<Unit>
}
