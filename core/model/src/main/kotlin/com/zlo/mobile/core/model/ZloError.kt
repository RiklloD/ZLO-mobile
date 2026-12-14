package com.zlo.mobile.core.model

sealed class ZloError(
    override val message: String,
    override val cause: Throwable? = null,
) : Exception(message, cause) {
    class Unreachable(val host: String, cause: Throwable? = null) :
        ZloError("Could not reach $host. Check that it is awake and on your tailnet.", cause)

    class Unauthorized(message: String = "Device token was rejected or revoked.") :
        ZloError(message)

    class ScopeRequired(val scope: String) :
        ZloError("This device lacks the '$scope' permission. Re-pair with full scopes.")

    class NotFound(message: String = "Not found") : ZloError(message)

    class RateLimited(val retryAfterSeconds: Int?) :
        ZloError(
            if (retryAfterSeconds != null) {
                "Rate limited. Retry in ${retryAfterSeconds}s."
            } else {
                "Too many requests. Wait a moment and try again."
            },
        )

    class Refused(val code: String, message: String) : ZloError(message)

    class ProtocolMismatch(val expected: Int, val found: Int) :
        ZloError("Server protocol v$found is incompatible with this app (v$expected).")

    class DifferentMachine(val expectedLabel: String, val foundId: String) :
        ZloError("Address answered as a different ZLO host ($foundId instead of $expectedLabel).")

    class CleartextBlocked(val host: String) :
        ZloError("Blocked insecure HTTP to $host. Use HTTPS (Tailscale) or allow loopback/tailnet IP.")

    class UnsupportedFeature(message: String) : ZloError(message)

    class Http(val statusCode: Int, message: String) : ZloError(message)

    class Decode(message: String, cause: Throwable? = null) : ZloError(message, cause)
}
