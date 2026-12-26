package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.CapabilityActivityView
import com.zlo.mobile.core.model.FinalReplyView
import com.zlo.mobile.core.model.GateDetailItem
import com.zlo.mobile.core.model.GatePromptView
import com.zlo.mobile.core.model.InboxChangedEvent
import com.zlo.mobile.core.model.InboxStreamEvent
import com.zlo.mobile.core.model.MissionHintEvent
import com.zlo.mobile.core.model.ProgressUpdateView
import com.zlo.mobile.core.model.StreamStatus
import com.zlo.mobile.core.model.SubmitAck
import com.zlo.mobile.core.model.ThreadStreamEvent
import com.zlo.mobile.core.model.ZloJson
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** One dispatched Server-Sent Event. */
data class SseEvent(val id: String?, val event: String, val data: String)

/** Why a stream ended for good (no further reconnects). Exposed as the `reason` of CLOSED events. */
sealed interface RawStreamEvent {
    data class Status(val live: Boolean) : RawStreamEvent
    data class Frame(val data: String) : RawStreamEvent
    data class Ended(val reason: String) : RawStreamEvent
}

object SseCloseReason {
    const val SUPERSEDED = "superseded"
    const val UNAUTHORIZED = "unauthorized"
    const val NOT_FOUND = "not_found"
    const val UNSUPPORTED = "unsupported"
}

/**
 * ZLO's SSE transport for `/threads/{id}/events` and `/inbox/events`.
 *
 * - Dedicated client with a 60s read timeout: the watchdog for ZLO's 25s keep-alive comments.
 * - `Authorization: Bearer` header only; `Last-Event-ID` resent on thread reconnects
 *   (keep-alives never move the cursor).
 * - 204 → superseded by a newer generation: stop, no retry.
 * - 401/403 → stop (auth). 404 → thread gone / inbox stream unsupported: stop.
 * - 429 → [StreamStatus.POLLING_FALLBACK] with a long, Retry-After-honoring pause.
 * - Clean EOF after ≥15s (ZLO's ~5 min `SSE_MAX_LIFETIME`) → resume immediately.
 * - Transient errors → jittered backoff 1/2/4/8/16/30s honoring `Retry-After`;
 *   attempts reset once a connection stayed open ≥15s.
 */
class ZloSseClient(
    baseClient: OkHttpClient,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000L },
    private val random: Random = Random.Default,
) {
    val http: OkHttpClient = ZloHttp.sseClient(baseClient)

    fun threadEvents(target: ApiTarget, threadId: String, lane: StreamLane): Flow<ThreadStreamEvent> =
        loop(
            target = target,
            segments = ZloApiClient.v2("threads", threadId, "events"),
            lane = lane,
            inbox = false,
            decode = ::decodeThreadFrame,
        ).mapNotNull { signal ->
            when (signal) {
                is Signal.Status -> ThreadStreamEvent.StatusChanged(signal.status, signal.attempt, signal.delaySeconds, signal.reason)
                is Signal.Event -> signal.value
                is Signal.Ended -> ThreadStreamEvent.StatusChanged(StreamStatus.CLOSED, reason = signal.reason)
            }
        }

    /** The same stream with its frames as they came, for a reader with types of its own (`:blood`). */
    fun rawThreadEvents(target: ApiTarget, threadId: String, lane: StreamLane): Flow<RawStreamEvent> =
        loop(
            target = target,
            segments = ZloApiClient.v2("threads", threadId, "events"),
            lane = lane,
            inbox = false,
            decode = { e -> if (e.event == "keep_alive") Decoded(null, null) else Decoded(e.id, e.data) },
        ).map { signal ->
            when (signal) {
                is Signal.Status -> RawStreamEvent.Status(signal.status == StreamStatus.LIVE)
                is Signal.Event -> RawStreamEvent.Frame(signal.value)
                is Signal.Ended -> RawStreamEvent.Ended(signal.reason)
            }
        }

    /** The hints of Mission Control, or of the inbox alone, as they came (`:blood`). */
    fun rawHints(target: ApiTarget, mission: Boolean, lane: StreamLane): Flow<RawStreamEvent> =
        loop(
            target = target,
            segments = ZloApiClient.v2(if (mission) "mission" else "inbox", "events"),
            lane = lane,
            inbox = true,
            decode = { e -> if (e.event == "keep_alive") Decoded(null, null) else Decoded(null, e.data) },
        ).map { signal ->
            when (signal) {
                is Signal.Status -> RawStreamEvent.Status(signal.status == StreamStatus.LIVE)
                is Signal.Event -> RawStreamEvent.Frame(signal.value)
                is Signal.Ended -> RawStreamEvent.Ended(signal.reason)
            }
        }

    fun inboxEvents(target: ApiTarget, lane: StreamLane): Flow<InboxStreamEvent> =
        hintEvents(target, ZloApiClient.v2("inbox", "events"), lane, ::decodeInboxEvent)

    /**
     * Mission Control's hints. They come from the same small per-user pool of streams as the
     * inbox's, and tell of everything those do, so a lane carries one or the other.
     */
    fun missionEvents(target: ApiTarget, lane: StreamLane): Flow<InboxStreamEvent> =
        hintEvents(target, ZloApiClient.v2("mission", "events"), lane, ::decodeMissionEvent)

    private fun hintEvents(
        target: ApiTarget,
        segments: List<String>,
        lane: StreamLane,
        decode: (SseEvent) -> Decoded<InboxStreamEvent>,
    ): Flow<InboxStreamEvent> =
        flow {
            loop(
                target = target,
                segments = segments,
                lane = lane,
                inbox = true,
                decode = decode,
            ).collect { signal ->
                when (signal) {
                    is Signal.Status -> emit(
                        InboxStreamEvent.StatusChanged(signal.status, signal.attempt, signal.delaySeconds, signal.reason),
                    )
                    is Signal.Event -> emit(signal.value)
                    is Signal.Ended -> if (signal.reason == SseCloseReason.UNSUPPORTED) {
                        emit(InboxStreamEvent.Unsupported)
                    } else {
                        emit(InboxStreamEvent.StatusChanged(StreamStatus.CLOSED, reason = signal.reason))
                        emit(InboxStreamEvent.Closed(signal.reason))
                    }
                }
            }
        }

    // ------------------------------------------------------------------ engine

    internal sealed interface Signal<out E> {
        data class Status(val status: StreamStatus, val attempt: Int = 0, val delaySeconds: Int = 0, val reason: String? = null) :
            Signal<Nothing>

        data class Event<E>(val value: E) : Signal<E>
        data class Ended(val reason: String) : Signal<Nothing>
    }

    /** A decoded event: the cursor it carries (null = do not move `Last-Event-ID`) and the value to emit. */
    internal data class Decoded<E>(val cursor: String?, val value: E?)

    private sealed interface Outcome {
        data object Resume : Outcome
        data class Retry(val stable: Boolean, val retryAfterSeconds: Int?, val rateLimited: Boolean, val reason: String?) : Outcome
        data class Stop(val reason: String) : Outcome
    }

    private fun <E> loop(
        target: ApiTarget,
        segments: List<String>,
        lane: StreamLane,
        inbox: Boolean,
        decode: (SseEvent) -> Decoded<E>,
    ): Flow<Signal<E>> = flow {
        val subscription = lane.claim()
        var lastEventId: String? = null
        var attempt = 0
        try {
            emit(Signal.Status(StreamStatus.CONNECTING))
            while (true) {
                val generation = lane.nextGeneration(subscription)
                if (generation == null) {
                    emit(Signal.Ended(SseCloseReason.SUPERSEDED))
                    return@flow
                }
                val outcome = connectOnce(target, segments, lane, subscription, generation, inbox, lastEventId, decode) {
                    lastEventId = it
                }
                when (outcome) {
                    Outcome.Resume -> attempt = 0
                    is Outcome.Stop -> {
                        emit(Signal.Ended(outcome.reason))
                        return@flow
                    }
                    is Outcome.Retry -> {
                        if (!lane.isCurrent(subscription)) {
                            emit(Signal.Ended(SseCloseReason.SUPERSEDED))
                            return@flow
                        }
                        if (outcome.stable) attempt = 0
                        val step = BACKOFF_STEPS_SECONDS[min(attempt, BACKOFF_STEPS_SECONDS.lastIndex)]
                        val delaySeconds = if (outcome.rateLimited) {
                            max(outcome.retryAfterSeconds ?: RATE_LIMIT_PAUSE_SECONDS, step)
                        } else {
                            max(outcome.retryAfterSeconds ?: step, step)
                        }
                        attempt += 1
                        val status = if (outcome.rateLimited) StreamStatus.POLLING_FALLBACK else StreamStatus.RECONNECTING
                        emit(Signal.Status(status, attempt, delaySeconds, outcome.reason))
                        sleeper(jitterMillis(delaySeconds))
                    }
                }
            }
        } finally {
            lane.release(subscription)
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun <E> FlowCollector<Signal<E>>.connectOnce(
        target: ApiTarget,
        segments: List<String>,
        lane: StreamLane,
        subscription: Long,
        generation: Long,
        inbox: Boolean,
        lastEventId: String?,
        decode: (SseEvent) -> Decoded<E>,
        onCursor: (String) -> Unit,
    ): Outcome {
        val url = ZloApiClient.buildUrl(
            target.baseUrl,
            segments,
            listOf("connection_id" to lane.connectionId, "connection_generation" to generation.toString()),
        )
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .apply {
                if (!target.token.isNullOrEmpty()) header("Authorization", "Bearer ${target.token}")
                if (!inbox && !lastEventId.isNullOrEmpty()) header("Last-Event-ID", lastEventId)
            }
            .build()
        val call = http.newCall(request)
        if (!lane.attach(subscription, call)) return Outcome.Stop(SseCloseReason.SUPERSEDED)

        var openedAt: Long? = null
        return try {
            coroutineScope {
                // Blocking socket reads ignore coroutine cancellation: cancel the call instead.
                val watchdog = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        call.cancel()
                    }
                }
                try {
                    call.execute().use { response ->
                        when (response.code) {
                            200 -> Unit
                            204 -> return@coroutineScope Outcome.Stop(SseCloseReason.SUPERSEDED)
                            401, 403 -> return@coroutineScope Outcome.Stop(SseCloseReason.UNAUTHORIZED)
                            404 -> return@coroutineScope Outcome.Stop(
                                if (inbox) SseCloseReason.UNSUPPORTED else SseCloseReason.NOT_FOUND,
                            )
                            429 -> return@coroutineScope Outcome.Retry(
                                stable = false,
                                retryAfterSeconds = response.header("Retry-After")?.trim()?.toIntOrNull(),
                                rateLimited = true,
                                reason = "rate limited (429)",
                            )
                            else -> return@coroutineScope Outcome.Retry(
                                stable = false,
                                retryAfterSeconds = response.header("Retry-After")?.trim()?.toIntOrNull(),
                                rateLimited = false,
                                reason = "HTTP ${response.code}",
                            )
                        }
                        openedAt = clockMillis()
                        emit(Signal.Status(StreamStatus.LIVE))
                        val source = response.body?.source() ?: return@coroutineScope Outcome.Retry(false, null, false, "empty body")
                        pump(source, decode, onCursor, openedAt!!)
                    }
                } finally {
                    watchdog.cancel()
                }
            }
        } catch (e: IOException) {
            if (!lane.isCurrent(subscription)) {
                Outcome.Stop(SseCloseReason.SUPERSEDED)
            } else {
                val stable = openedAt?.let { clockMillis() - it >= STABLE_AFTER_MS } ?: false
                Outcome.Retry(stable = stable, retryAfterSeconds = null, rateLimited = false, reason = e.message ?: e.javaClass.simpleName)
            }
        } finally {
            lane.detach(call)
        }
    }

    private suspend fun <E> FlowCollector<Signal<E>>.pump(
        source: BufferedSource,
        decode: (SseEvent) -> Decoded<E>,
        onCursor: (String) -> Unit,
        openedAt: Long,
    ): Outcome {
        val parser = SseParser()
        while (true) {
            val line = source.readUtf8Line()
            if (line == null) {
                // Clean server EOF: after ZLO's max lifetime this is routine — resume at once.
                val stable = clockMillis() - openedAt >= STABLE_AFTER_MS
                return if (stable) Outcome.Resume else Outcome.Retry(false, null, false, "stream ended early")
            }
            val event = parser.feed(line) ?: continue
            if (event.event == "stream_error") {
                val obj = parseObject(event.data)
                val retryable = (obj?.get("retryable") as? JsonPrimitive)?.booleanOrNull ?: true
                val reason = obj?.str("kind") ?: obj?.str("error") ?: "stream error"
                if (retryable) {
                    val stable = clockMillis() - openedAt >= STABLE_AFTER_MS
                    return Outcome.Retry(stable, null, false, reason)
                }
                return Outcome.Stop(reason)
            }
            val decoded = decode(event)
            decoded.cursor?.takeIf { it.isNotEmpty() }?.let(onCursor)
            decoded.value?.let { emit(Signal.Event(it)) }
        }
    }

    private fun jitterMillis(seconds: Int): Long {
        val factor = 0.8 + random.nextDouble() * 0.4
        return (seconds * 1000L * factor).toLong()
    }

    companion object {
        val BACKOFF_STEPS_SECONDS = intArrayOf(1, 2, 4, 8, 16, 30)
        const val STABLE_AFTER_MS = 15_000L
        const val RATE_LIMIT_PAUSE_SECONDS = 30

        private val json = ZloJson.instance

        /** Thread frames: `{cursor, type, ...payload}`. Keep-alives yield nothing and never move the cursor. */
        internal fun decodeThreadFrame(event: SseEvent): Decoded<ThreadStreamEvent> {
            val obj = parseObject(event.data) ?: return Decoded(null, null)
            val type = obj.str("type") ?: event.event
            if (type == "keep_alive" || event.event == "keep_alive") return Decoded(null, null)
            val jsonCursor = obj.str("cursor")
            // Server `parse_cursor_token` uses serde_json::from_str, expecting a JSON-encoded
            // cursor string matching SSE `id:`. Prefer the frame's own `cursor` JSON-encoded
            // (so a stale `id:` inherited from a prior keep_alive never pollutes it), falling
            // back to `event.id` verbatim when the JSON payload carries no `cursor`.
            val resumeId = jsonCursor?.let { JsonPrimitive(it).toString() }
                ?: event.id?.takeIf { it.isNotEmpty() }
            val gateObj = (obj["prompt"] as? JsonObject) ?: (obj["gate"] as? JsonObject)
            val frame = ThreadStreamEvent.Frame(
                cursor = jsonCursor ?: event.id,
                type = type,
                rawPayload = obj,
                progress = obj.decodeField("progress", ProgressUpdateView.serializer()),
                activity = obj.decodeField("activity", CapabilityActivityView.serializer()),
                gate = gateObj?.let(::decodeGatePrompt),
                finalReply = obj.decodeField("reply", FinalReplyView.serializer())
                    ?: obj.decodeField("final_reply", FinalReplyView.serializer()),
                ack = obj.decodeField("ack", SubmitAck.serializer()),
            )
            return Decoded(resumeId, frame)
        }

        /**
         * Decodes both ZLO's canonical `GatePromptView` (`headline`, `body`, `gate_kind`,
         * `approval_context { tool_name, reason, details }`) and direct mobile DTO fields.
         */
        internal fun decodeGatePrompt(obj: JsonObject): GatePromptView? {
            val base = runCatching { json.decodeFromJsonElement(GatePromptView.serializer(), obj) }.getOrNull()
                ?: GatePromptView()
            val ctx = obj["approval_context"] as? JsonObject
            val title = obj.str("headline")
                ?: obj.str("title")
                ?: base.title
            val summary = obj.str("body")
                ?: obj.str("summary")
                ?: ctx?.str("reason")
                ?: base.summary
            val capabilityId = obj.str("capability_id")
                ?: ctx?.str("tool_name")
                ?: ctx?.str("capability_id")
                ?: base.capabilityId
            val details = base.details.ifEmpty {
                extractGateDetails(ctx?.get("details")) + extractGateDetails(obj["details"])
            }
            val turnRunId = obj.str("turn_run_id") ?: base.turnRunId
            val gateRef = obj.str("gate_ref") ?: base.gateRef
            if (gateRef.isEmpty() && title == "Approval required" && summary == null && capabilityId == null) {
                return null
            }
            return base.copy(
                turnRunId = turnRunId,
                gateRef = gateRef,
                gateKind = obj.str("gate_kind") ?: base.gateKind,
                title = title,
                summary = summary,
                capabilityId = capabilityId,
                details = details,
            )
        }

        private fun extractGateDetails(element: JsonElement?): List<GateDetailItem> = when (element) {
            is kotlinx.serialization.json.JsonArray -> element.mapNotNull { item ->
                when (item) {
                    is JsonObject -> {
                        val label = item.str("label") ?: item.str("key") ?: return@mapNotNull null
                        val value = item.str("value") ?: return@mapNotNull null
                        GateDetailItem(label, value)
                    }
                    is JsonPrimitive -> item.contentOrNull?.let { GateDetailItem("Detail", it) }
                    else -> null
                }
            }
            is JsonObject -> element.entries.mapNotNull { (k, v) ->
                val text = (v as? JsonPrimitive)?.contentOrNull ?: v.toString()
                GateDetailItem(k, text)
            }
            else -> emptyList()
        }

        internal fun decodeInboxEvent(event: SseEvent): Decoded<InboxStreamEvent> {
            val obj = parseObject(event.data) ?: return Decoded(null, null)
            val changed = runCatching { json.decodeFromJsonElement(InboxChangedEvent.serializer(), obj) }.getOrNull()
                ?: return Decoded(null, null)
            if (changed.kind.isNotEmpty() && changed.kind != "inbox_changed") return Decoded(null, null)
            return Decoded(null, InboxStreamEvent.Changed(changed.threadIds))
        }

        internal fun decodeMissionEvent(event: SseEvent): Decoded<InboxStreamEvent> {
            val obj = parseObject(event.data) ?: return Decoded(null, null)
            if ("revision" !in obj) return Decoded(null, null)
            val hint = runCatching { json.decodeFromJsonElement(MissionHintEvent.serializer(), obj) }.getOrNull()
                ?: return Decoded(null, null)
            return Decoded(null, InboxStreamEvent.Changed(hint.threadIds, hint))
        }

        private fun parseObject(data: String): JsonObject? =
            runCatching { json.parseToJsonElement(data) as? JsonObject }.getOrNull()

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

        private fun <T> JsonObject.decodeField(key: String, deserializer: DeserializationStrategy<T>): T? {
            val element: JsonElement = this[key] ?: return null
            if (element !is JsonObject) return null
            return runCatching { json.decodeFromJsonElement(deserializer, element) }.getOrNull()
        }
    }
}

/** Incremental `text/event-stream` line parser (WHATWG semantics, minus `retry`). */
internal class SseParser {
    private var id: String? = null
    private var eventName: String? = null
    private val data = StringBuilder()
    private var hasData = false

    /** Feeds one line; returns an event when a blank line dispatches one. */
    fun feed(line: String): SseEvent? {
        if (line.isEmpty()) {
            if (!hasData) {
                eventName = null
                return null
            }
            val event = SseEvent(id, eventName ?: "message", data.toString())
            data.setLength(0)
            hasData = false
            eventName = null
            return event
        }
        if (line.startsWith(":")) return null // comment / keep-alive
        val colon = line.indexOf(':')
        val field = if (colon == -1) line else line.substring(0, colon)
        var value = if (colon == -1) "" else line.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "data" -> {
                if (hasData) data.append('\n')
                data.append(value)
                hasData = true
            }
            "event" -> eventName = value
            "id" -> if (!value.contains('\u0000')) id = value
        }
        return null
    }
}
