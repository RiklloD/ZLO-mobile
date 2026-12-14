package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.ZloError
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Follows redirects only within the same origin (scheme, host and port).
 *
 * The client is built with `followRedirects(false)`; this interceptor is the only
 * redirect follower. A redirect to another origin, or from HTTPS down to HTTP, would
 * carry the Bearer token or a pairing code past the transport rule, so it is refused
 * with a [ZloTransportException].
 */
class SameOriginRedirectInterceptor(private val maxRedirects: Int = 5) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var response = chain.proceed(request)
        var hops = 0
        while (response.isRedirect) {
            val location = response.header("Location") ?: return response
            val target = request.url.resolve(location) ?: return response
            if (!isSafeRedirect(request.url, target)) {
                response.close()
                throw ZloTransportException(
                    ZloError.Refused(
                        "unsafe_redirect",
                        "Refused a redirect from ${TransportRules.originOf(request.url)} to " +
                            "${TransportRules.originOf(target)}: credentials never leave the paired origin.",
                    ),
                )
            }
            if (++hops > maxRedirects) {
                response.close()
                throw ZloTransportException(ZloError.Refused("too_many_redirects", "Too many redirects."))
            }
            response.close()
            val builder = request.newBuilder().url(target)
            // 303 (and legacy 301/302 on POST) become GET without a body.
            if (response.code == 303 || ((response.code == 301 || response.code == 302) && request.method == "POST")) {
                builder.method("GET", null)
                builder.removeHeader("Content-Type").removeHeader("Content-Length")
            }
            request = builder.build()
            response = chain.proceed(request)
        }
        return response
    }

    companion object {
        fun isSafeRedirect(from: HttpUrl, to: HttpUrl): Boolean =
            from.scheme == to.scheme &&
                from.host.equals(to.host, ignoreCase = true) &&
                from.port == to.port
    }
}
