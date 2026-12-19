package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.ZloError
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * An [IOException] carrying a typed [ZloError] out of an OkHttp interceptor.
 *
 * Interceptors must throw [IOException]s (anything else crashes OkHttp's async
 * dispatcher), so policy refusals travel wrapped and are unwrapped by
 * [ZloErrors.from].
 */
class ZloTransportException(val error: ZloError) : IOException(error.message, error)

/** Host classification and origin normalization shared by every network path. */
object TransportRules {
    /** Loopback, plus the Android emulator's alias for the host machine. */
    fun isLoopbackOrEmulator(host: String): Boolean {
        val h = host.trim().trim('[', ']').lowercase()
        if (h == "localhost" || h == "::1" || h == "0:0:0:0:0:0:0:1" || h == "10.0.2.2") return true
        val octets = ipv4Octets(h) ?: return false
        return octets[0] == 127
    }

    /** Tailscale's CGNAT range `100.64.0.0/10` (100.64.x.x – 100.127.x.x), or its ULA `fd7a:115c:a1e0::/48`. */
    fun isTailnetAddress(host: String): Boolean {
        val h = host.trim().trim('[', ']').lowercase()
        ipv4Octets(h)?.let { return it[0] == 100 && it[1] in 64..127 }
        return h.startsWith("fd7a:115c:a1e0:")
    }

    fun isCleartextAllowed(host: String, confirmedHosts: Set<String> = emptySet()): Boolean =
        isLoopbackOrEmulator(host) ||
            isTailnetAddress(host) ||
            confirmedHosts.any { it.equals(host.trim('[', ']'), ignoreCase = true) }

    /**
     * `HTTPS://Box.ts.net:8443/pair#code=…` → `https://box.ts.net:8443`.
     * Returns null for anything that is not an http(s) URL with a host and no userinfo.
     */
    fun normalizeOrigin(raw: String): String? {
        val trimmed = raw.trim()
        if (!trimmed.contains("://")) return null
        val scheme = trimmed.substringBefore("://").lowercase()
        if (scheme != "http" && scheme != "https") return null
        val authority = trimmed.substringAfter("://").split('/', '?', '#').first()
        if (authority.isEmpty() || authority.contains('@') || authority.any { it.isWhitespace() }) return null
        val url = "$scheme://$authority/".toHttpUrlOrNull() ?: return null
        return originOf(url)
    }

    fun originOf(url: HttpUrl): String {
        val host = if (url.host.contains(':')) "[${url.host}]" else url.host
        val defaultPort = HttpUrl.defaultPort(url.scheme)
        return if (url.port == defaultPort) "${url.scheme}://$host" else "${url.scheme}://$host:${url.port}"
    }

    fun hostOf(urlOrOrigin: String): String =
        urlOrOrigin.toHttpUrlOrNull()?.host
            ?: urlOrOrigin.substringAfter("://").split('/', '?', '#').first().substringBefore(':')

    private fun ipv4Octets(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for ((i, p) in parts.withIndex()) {
            if (p.isEmpty() || p.length > 3 || !p.all { it.isDigit() }) return null
            val v = p.toInt()
            if (v > 255) return null
            out[i] = v
        }
        return out
    }
}

/** OkHttp clients for ZLO. One base client per app; SSE derives a long-read variant from it. */
object ZloHttp {
    const val USER_AGENT = "ZLO-Mobile-Android/0.1.0"

    fun baseClient(confirmedInsecureHosts: () -> Set<String>): OkHttpClient =
        OkHttpClient.Builder()
            // Opening a thread fires ~9 reads at once, plus two SSE streams on the same
            // host. OkHttp's default of 5 per host made half of them queue behind the rest.
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 16; maxRequests = 32 })
            // Keep warm sockets around: a new TLS handshake over a relayed tailnet costs
            // several round trips.
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            // Redirects are followed only by SameOriginRedirectInterceptor.
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(SameOriginRedirectInterceptor())
            .addInterceptor(CleartextAllowlistInterceptor(confirmedInsecureHosts))
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }
            .build()

    /**
     * SSE variant: 60s read timeout is the watchdog for ZLO's 25s keep-alive comments
     * (OkHttp's 10s default would kill healthy idle streams), no call timeout.
     */
    fun sseClient(base: OkHttpClient): OkHttpClient =
        base.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
}
