package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.model.ZloJson
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

/** Maps HTTP statuses, ZLO error envelopes and transport failures to [ZloError]. */
object ZloErrors {
    /** ZLO's pairing error codes, with friendly copy for the Connect screen. */
    private val pairingMessages = mapOf(
        "invalid_code" to "That code did not work: it may be mistyped, used or expired. Run \"zlo pair\" for a new one.",
        "not_owner" to "This computer belongs to someone else on your tailnet. Ask its owner for a pairing code.",
        "tailnet_pairing_disabled" to "One-click pairing is off on this computer. Enter a pairing code from it.",
        "rate_limited" to "Too many tries. Wait a minute, then try again.",
    )

    fun from(t: Throwable, host: String): ZloError = when (t) {
        is ZloError -> t
        is ZloTransportException -> t.error
        is CancellationException -> throw t
        is SerializationException, is IllegalArgumentException ->
            ZloError.Decode("Unexpected response from $host.", t)
        is UnknownHostException, is SocketTimeoutException, is IOException -> ZloError.Unreachable(host, t)
        else -> ZloError.Decode(t.message ?: t.javaClass.simpleName, t)
    }

    /**
     * A non-2xx answer. `403 {"error":"scope_required","scope":"…"}` becomes
     * [ZloError.ScopeRequired]; pairing codes become [ZloError.Refused].
     */
    fun fromStatus(status: Int, body: String, retryAfterHeader: String? = null): ZloError {
        val envelope = parseObject(body)
        val code = envelope?.string("validation_code")
            ?: envelope?.string("kind")
            ?: envelope?.string("error")
        if (code == "scope_required") {
            return ZloError.ScopeRequired(envelope?.string("scope") ?: "unknown")
        }
        if (code != null && code in pairingMessages) {
            return ZloError.Refused(code, pairingMessages.getValue(code))
        }
        return when (status) {
            401 -> ZloError.Unauthorized()
            // Only 401 means "token rejected"; a plain 403 is a per-call permission refusal.
            403 -> ZloError.Http(
                403,
                code?.let { "Not allowed: ${humanize(it)}." } ?: "This device is not allowed to do that.",
            )
            404 -> ZloError.NotFound(code?.let(::humanize) ?: "Not found")
            429 -> ZloError.RateLimited(retryAfterHeader?.trim()?.toIntOrNull())
            else -> {
                val message = when {
                    code != null -> humanize(code) + (envelope?.string("field")?.let { " ($it)" } ?: "")
                    body.isNotBlank() && body.length <= 200 && !body.trimStart().startsWith("{") -> body.trim()
                    else -> "Request failed"
                }
                ZloError.Http(status, "$message (HTTP $status)")
            }
        }
    }

    /** HTTP 200 `{"ok":false,"error":code,"message":text}` → [ZloError.Refused], else null. */
    fun refusalOrNull(obj: JsonObject): ZloError.Refused? {
        val ok = (obj["ok"] as? JsonPrimitive)?.contentOrNull
        if (ok != "false") return null
        val code = obj.string("error") ?: "refused"
        val message = obj.string("message") ?: humanize(code)
        return ZloError.Refused(code, message)
    }

    fun humanize(token: String): String {
        val words = token.replace('_', ' ').replace('-', ' ').trim()
        return words.replaceFirstChar { it.uppercaseChar() }
    }

    private fun parseObject(body: String): JsonObject? =
        runCatching { ZloJson.instance.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}
