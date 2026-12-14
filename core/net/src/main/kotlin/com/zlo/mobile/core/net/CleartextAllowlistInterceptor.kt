package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.ZloError
import okhttp3.Interceptor
import okhttp3.Response

/**
 * The app manifest permits cleartext so the Tailscale private listener
 * (`http://100.x.y.z:<port>`) and local dev (`http://127.0.0.1:3000`) work.
 * This interceptor is the real gate:
 *
 * - HTTPS: allowed to any host (normal certificate checks).
 * - HTTP: only loopback / emulator host, Tailscale CGNAT `100.64.0.0/10`,
 *   or hosts the person explicitly confirmed (`allowInsecureLocal`).
 *
 * It also refuses any URL that carries a credential in its query string:
 * tokens travel only in the `Authorization: Bearer` header.
 */
class CleartextAllowlistInterceptor(
    private val confirmedInsecureHosts: () -> Set<String> = { emptySet() },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (FORBIDDEN_QUERY_KEYS.any { url.queryParameter(it) != null }) {
            throw ZloTransportException(
                ZloError.Refused("token_in_url", "Refused to send a credential in a URL query string."),
            )
        }
        if (!url.isHttps && !TransportRules.isCleartextAllowed(url.host, confirmedInsecureHosts())) {
            throw ZloTransportException(ZloError.CleartextBlocked(url.host))
        }
        return chain.proceed(chain.request())
    }

    private companion object {
        val FORBIDDEN_QUERY_KEYS = listOf("token", "access_token", "auth", "bearer")
    }
}
