package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.ZLO_PROTOCOL_VERSION
import com.zlo.mobile.core.model.ZloError
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException

/**
 * "Continue on another computer", carried by this phone exactly as the desktop app
 * carries it: the thread is read part by part from the computer it is on
 * (`POST /threads/{id}/move/export`) and posted to the other (`POST /thread-arrivals`)
 * over the two connections the phone already holds, then the source is told where it
 * went (`POST /threads/{id}/move/done`). The computers never talk to each other.
 *
 * The header comes on part 0 and goes with every part. A thread the target already
 * holds whole stops after the first part and still marks the source, so a send cut
 * short before its last step can be finished by sending again.
 */
class ThreadMover(
    private val api: ZloApiClient,
    private val store: DataStoreConnectionStore,
    private val probeTimeoutMillis: Long = 4_000L,
    private val rateWaitMillis: Long = 2_000L,
) {
    /** One computer as the carrier names it to the other. */
    data class End(val environmentId: String, val label: String)

    /**
     * A verified route to a saved computer that is not the active one: its descriptor
     * must report the saved `environment_id` before the token is ever sent.
     */
    suspend fun resolve(env: SavedEnvironment): ApiTarget {
        val token = store.getToken(env.environmentId)
            ?: throw ZloError.Unauthorized("No device token is saved for ${env.label}. Pair it again.")
        val saved = env.routes.sortedBy { it.kind.ordinal }.map { it.url }
        val candidates = (saved + PortProber.fallbackOriginsForSaved(env.routes)).distinct()
        for (url in candidates) {
            val descriptor = try {
                api.fetchDescriptor(url, probeTimeoutMillis)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            if (descriptor.protocolVersion == ZLO_PROTOCOL_VERSION && descriptor.environmentId == env.environmentId) {
                return ApiTarget(url, token)
            }
        }
        throw ZloError.Unreachable(env.label)
    }

    /** Carries [threadId] from [source] to [target]; returns the thread's id on the target. */
    suspend fun move(source: ApiTarget, from: End, target: ApiTarget, to: End, threadId: String): String {
        var part = 0
        var header: JsonElement? = null
        var arrived: String? = null
        while (true) {
            val page = patiently { api.moveExport(source, threadId, part) }
            page["header"]?.takeIf { it !is JsonNull }?.let { header = it }
            val next = (page["next_part"] as? JsonPrimitive)?.intOrNull
            val request = buildJsonObject {
                put("from_environment_id", from.environmentId)
                put("from_label", from.label)
                put("header", header ?: throw ZloError.Decode("The first part had no header."))
                put("first_row", page["first_row"] ?: JsonPrimitive(0))
                page["rows"]?.let { put("rows", it) }
                page["file"]?.takeIf { it !is JsonNull }?.let { put("file", it) }
                put("done", next == null)
            }
            val answer = patiently { api.moveImport(target, request) }
            val id = (answer["thread_id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: throw ZloError.Decode("${to.label} did not say which thread it made.")
            if (arrived != null && arrived != id) throw ZloError.Decode("${to.label} answered with a different thread.")
            arrived = id
            val alreadyHere = (answer["already_here"] as? JsonPrimitive)?.booleanOrNull == true
            if (next == null || alreadyHere) break
            if (next >= MAX_PARTS) throw ZloError.Decode("This thread has too many parts.")
            part = next
        }
        val arrivedId = checkNotNull(arrived)
        patiently { api.moveDone(source, threadId, to.environmentId, to.label, arrivedId) }
        return arrivedId
    }

    /** [call], again after a wait while the computer answers 429: a send never fails for being long. */
    private suspend fun <T> patiently(call: suspend () -> T): T {
        var waits = 0
        while (true) {
            try {
                return call()
            } catch (e: ZloError) {
                // The computers' 429 carries the code `rate_limited`, which reads as a pairing refusal.
                val busy = e is ZloError.RateLimited || (e is ZloError.Refused && e.code == "rate_limited")
                if (!busy || ++waits > RATE_WAITS) throw e
                delay(rateWaitMillis)
            }
        }
    }

    companion object {
        /** Most parts one thread is read in (row pages plus attachments). */
        const val MAX_PARTS = 512
        private const val RATE_WAITS = 90
    }
}
