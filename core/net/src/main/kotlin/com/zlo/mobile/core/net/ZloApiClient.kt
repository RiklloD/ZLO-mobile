package com.zlo.mobile.core.net

import com.zlo.mobile.core.model.ATTACHMENTS_ONLY_CONTENT
import com.zlo.mobile.core.model.AgentRequestItem
import com.zlo.mobile.core.model.AttentionKind
import com.zlo.mobile.core.model.AttentionReply
import com.zlo.mobile.core.model.CommandListResponse
import com.zlo.mobile.core.model.CommandOutcomeResponse
import com.zlo.mobile.core.model.DeviceListResponse
import com.zlo.mobile.core.model.DeviceRecord
import com.zlo.mobile.core.model.EnvironmentDescriptor
import com.zlo.mobile.core.model.ForkResponse
import com.zlo.mobile.core.model.GateResolution
import com.zlo.mobile.core.model.GitChangeResult
import com.zlo.mobile.core.model.GitDiffScope
import com.zlo.mobile.core.model.GitPatchView
import com.zlo.mobile.core.model.GitStatusView
import com.zlo.mobile.core.model.HistorySearchHit
import com.zlo.mobile.core.model.HistorySearchResponse
import com.zlo.mobile.core.model.InboxAction
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.GardenPlace
import com.zlo.mobile.core.model.MissionLedgerPage
import com.zlo.mobile.core.model.MissionMap
import com.zlo.mobile.core.model.MissionNovaThread
import com.zlo.mobile.core.model.MissionStartRequest
import com.zlo.mobile.core.model.MissionStartResponse
import com.zlo.mobile.core.model.OffloadResponse
import com.zlo.mobile.core.model.PairClient
import com.zlo.mobile.core.model.PairedDevice
import com.zlo.mobile.core.model.PairingCodeIssued
import com.zlo.mobile.core.model.PeerLinkSummary
import com.zlo.mobile.core.model.PeerLinksResponse
import com.zlo.mobile.core.model.ProductInboundAttachment
import com.zlo.mobile.core.model.ProfileIcon
import com.zlo.mobile.core.model.ProfileListResponse
import com.zlo.mobile.core.model.ProfileThreadCreateRequest
import com.zlo.mobile.core.model.ProfileThreadCreateResponse
import com.zlo.mobile.core.model.ProviderCatalogResponse
import com.zlo.mobile.core.model.QueueDoc
import com.zlo.mobile.core.model.SessionInfo
import com.zlo.mobile.core.model.SubmitAck
import com.zlo.mobile.core.model.ThreadGitAction
import com.zlo.mobile.core.model.ThreadGoalResponse
import com.zlo.mobile.core.model.ThreadGoalSetRequest
import com.zlo.mobile.core.model.ThreadLineageResponse
import com.zlo.mobile.core.model.ThreadRouteResponse
import com.zlo.mobile.core.model.ThreadTasksResponse
import com.zlo.mobile.core.model.TimelinePage
import com.zlo.mobile.core.model.WorktreeResponse
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.model.ZloJson
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Where an authenticated call goes: a verified route origin plus the device token. */
data class ApiTarget(val baseUrl: String, val token: String?) {
    override fun toString(): String = "ApiTarget(baseUrl=$baseUrl, token=<redacted>)"
}

/**
 * Typed calls to ZLO's real routes (`/.well-known/ironclaw/environment`, `/api/auth/...`,
 * `/api/webchat/v2/...`, `/api/agent-requests`, `/api/peer-links`).
 *
 * Every call throws [ZloError] on failure. Tokens go only in `Authorization: Bearer`.
 * Every mutation that the gateway treats as idempotent carries a `client_action_id`.
 */
class ZloApiClient(
    private val http: OkHttpClient,
    private val json: Json = ZloJson.instance,
) {
    // ---------------------------------------------------------------- public (no token)

    suspend fun fetchDescriptor(origin: String, timeoutMillis: Long = DESCRIPTOR_TIMEOUT_MS): EnvironmentDescriptor =
        call(
            ApiTarget(origin, null),
            "GET",
            listOf(".well-known", "ironclaw", "environment"),
            timeoutMillis = timeoutMillis,
            deserializer = EnvironmentDescriptor.serializer(),
        )

    suspend fun redeemPairingCode(origin: String, code: String, client: PairClient): PairedDevice =
        call(
            ApiTarget(origin, null),
            "POST",
            listOf("api", "auth", "pair"),
            body = buildJsonObject {
                put("code", code)
                put("client", pairClientJson(client))
            },
            deserializer = PairedDevice.serializer(),
        )

    suspend fun pairByTailnet(origin: String, client: PairClient): PairedDevice =
        call(
            ApiTarget(origin, null),
            "POST",
            listOf("api", "auth", "pair", "tailnet"),
            body = buildJsonObject { put("client", pairClientJson(client)) },
            deserializer = PairedDevice.serializer(),
        )

    // ---------------------------------------------------------------- devices

    suspend fun devices(t: ApiTarget): List<DeviceRecord> =
        call(t, "GET", listOf("api", "auth", "devices"), deserializer = DeviceListResponse.serializer()).devices

    suspend fun revokeDevice(t: ApiTarget, deviceId: String) {
        callUnit(t, "DELETE", listOf("api", "auth", "devices", deviceId))
    }

    suspend fun mintPairingCode(t: ApiTarget): PairingCodeIssued =
        call(
            t,
            "POST",
            listOf("api", "auth", "pairing-codes"),
            body = JsonObject(emptyMap()),
            deserializer = PairingCodeIssued.serializer(),
        )

    // ---------------------------------------------------------------- session / inbox / profiles

    suspend fun session(t: ApiTarget): SessionInfo =
        call(t, "GET", v2("session"), deserializer = SessionInfo.serializer())

    suspend fun inbox(t: ApiTarget): InboxListResponse =
        call(t, "GET", v2("inbox"), deserializer = InboxListResponse.serializer())

    /** One inbox read: the raw JSON (for the on-disk cache), its decoded form, and its ETag. */
    class InboxRead(val raw: String, val inbox: InboxListResponse, val etag: String?)

    /**
     * Reads the inbox, or returns null when the server says the caller already holds it
     * (`304` for [ifNoneMatch]). Decodes straight from the text: no intermediate tree.
     */
    suspend fun inboxIfChanged(t: ApiTarget, ifNoneMatch: String?): InboxRead? {
        val url = buildUrl(t.baseUrl, v2("inbox"))
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .apply {
                if (!t.token.isNullOrEmpty()) header("Authorization", "Bearer ${t.token}")
                if (!ifNoneMatch.isNullOrEmpty()) header("If-None-Match", ifNoneMatch)
            }
            .build()
        val (status, text, headers) = try {
            http.newCall(request).await().use { response ->
                Triple(response.code, response.body?.string().orEmpty(), response.headers)
            }
        } catch (e: Throwable) {
            throw ZloErrors.from(e, url.host)
        }
        if (status == 304) return null
        if (status !in 200..299) throw ZloErrors.fromStatus(status, text, headers["Retry-After"])
        val inbox = try {
            json.decodeFromString(InboxListResponse.serializer(), text)
        } catch (e: Exception) {
            throw ZloError.Decode("Unexpected response: ${e.message?.take(160)}", e)
        }
        return InboxRead(text, inbox, headers["ETag"])
    }

    suspend fun mutateInbox(t: ApiTarget, threadId: String, action: InboxAction, until: Long?): InboxListResponse =
        call(
            t,
            "POST",
            v2("inbox", threadId),
            body = buildJsonObject {
                put("action", json.encodeToJsonElement(InboxAction.serializer(), action))
                if (until != null) put("until", until)
            },
            deserializer = InboxListResponse.serializer(),
        )

    suspend fun profiles(t: ApiTarget): ProfileListResponse =
        call(t, "GET", v2("profiles"), deserializer = ProfileListResponse.serializer())

    suspend fun profileIcon(t: ApiTarget, profileId: String): ProfileIcon? =
        try {
            val element = callElement(t, "GET", v2("profiles", profileId, "icon"))
            if (element is JsonObject && element["data_base64"] != null) {
                decode(ProfileIcon.serializer(), element)
            } else {
                null
            }
        } catch (_: ZloError.NotFound) {
            null
        }

    suspend fun createProfileThread(t: ApiTarget, profileId: String, clientActionId: String): ProfileThreadCreateResponse =
        call(
            t,
            "POST",
            v2("profiles", profileId, "threads"),
            body = buildJsonObject {
                put("client_action_id", clientActionId)
            },
            deserializer = ProfileThreadCreateResponse.serializer(),
        )

    suspend fun searchHistory(t: ApiTarget, query: String): List<HistorySearchHit> {
        val element = callElement(t, "GET", v2("history", "search"), query = listOf("query" to query))
        val obj = element as? JsonObject ?: return emptyList()
        val threads = obj["threads"] as? JsonArray
        if (threads != null) {
            return threads.mapNotNull { it as? JsonObject }.map { thread ->
                val firstHit = (thread["hits"] as? JsonArray)?.firstOrNull() as? JsonObject
                HistorySearchHit(
                    threadId = thread.str("thread_id").orEmpty(),
                    title = thread.str("title"),
                    snippet = firstHit?.str("snippet"),
                    profileId = thread.str("profile_id"),
                    updatedAt = thread.str("updated_at"),
                )
            }
        }
        return decode(HistorySearchResponse.serializer(), obj).allHits
    }

    // ---------------------------------------------------------------- mission control

    /** The map: its raw JSON (for the on-disk cache) and its decoded form. */
    class MissionRead(val raw: String, val map: MissionMap)

    /** Throws [ZloError.NotFound] on a computer from before Mission Control. */
    suspend fun missionMap(t: ApiTarget): MissionRead {
        val text = callText(t, "GET", v2("mission", "map"), emptyList(), null, null)
        return try {
            MissionRead(text, json.decodeFromString(MissionMap.serializer(), text))
        } catch (e: Exception) {
            throw ZloError.Decode("Unexpected response: ${e.message?.take(160)}", e)
        }
    }

    suspend fun missionLedger(t: ApiTarget, profileId: String?, query: String?, cursor: String?, limit: Int): MissionLedgerPage =
        call(
            t,
            "GET",
            v2("mission", "ledger"),
            query = listOf("profile_id" to profileId, "query" to query?.trim()?.ifEmpty { null }, "cursor" to cursor, "limit" to limit.toString()),
            deserializer = MissionLedgerPage.serializer(),
        )

    suspend fun missionSeen(t: ApiTarget, kind: AttentionKind, sourceRef: String) = missionPost(t, "attention", "mark") {
        put("kind", json.encodeToJsonElement(AttentionKind.serializer(), kind))
        put("source_ref", sourceRef)
        put("action", "seen")
    }

    suspend fun missionRead(t: ApiTarget, threadId: String) = missionPost(t, "projects", "read") { put("thread_id", threadId) }

    suspend fun missionSettle(t: ApiTarget, threadIds: List<String>, settle: Boolean) = missionPost(t, "projects", "settle") {
        put("thread_ids", buildJsonArray { threadIds.forEach { add(JsonPrimitive(it)) } })
        put("settle", settle)
    }

    suspend fun missionHoldWord(t: ApiTarget, profileId: String, text: String) = missionPost(t, "keep") {
        put("action", "rule")
        put("profile_id", profileId)
        put("text", text)
    }

    suspend fun missionDrop(t: ApiTarget, id: String) = missionPost(t, "keep") {
        put("action", "drop")
        put("id", id)
    }

    suspend fun missionStart(t: ApiTarget, request: MissionStartRequest): MissionStartResponse =
        call(t, "POST", v2("mission", "start"), body = json.encodeToJsonElement(MissionStartRequest.serializer(), request),
            deserializer = MissionStartResponse.serializer())

    suspend fun missionNovaThread(t: ApiTarget, place: GardenPlace): MissionNovaThread =
        call(
            t,
            "POST",
            v2("mission", "nova", "thread"),
            body = buildJsonObject {
                put("from", buildJsonObject {
                    place.profileId?.let { put("profile_id", it) }
                    place.threadId?.let { put("thread_id", it) }
                })
            },
            deserializer = MissionNovaThread.serializer(),
        )

    /** Answers a question gate with one value: a pick (or words in its place), or free text. */
    suspend fun answerQuestion(t: ApiTarget, reply: AttentionReply.Answer) {
        callElement(
            t,
            "POST",
            v2("threads", reply.threadId, "runs", reply.runId, "gates", reply.gateRef, "resolve"),
            body = buildJsonObject {
                put("client_action_id", newClientActionId())
                put("resolution", "answered")
                put("answer", buildJsonObject {
                    put("values", buildJsonObject {
                        val value = JsonPrimitive(reply.value)
                        put(reply.fieldId, if (reply.asChoice) buildJsonArray { add(value) } else value)
                    })
                })
            },
        )
    }

    private suspend fun missionPost(t: ApiTarget, vararg path: String, body: JsonObjectBuilder.() -> Unit) {
        callElement(t, "POST", v2("mission", *path), body = buildJsonObject(body))
    }

    // ---------------------------------------------------------------- threads & messaging

    suspend fun deleteThread(t: ApiTarget, threadId: String) {
        callUnit(t, "DELETE", v2("threads", threadId))
    }

    suspend fun timeline(t: ApiTarget, threadId: String, limit: Int, cursor: String?): TimelinePage =
        call(
            t,
            "GET",
            v2("threads", threadId, "timeline"),
            query = listOf("limit" to limit.toString(), "cursor" to cursor),
            deserializer = TimelinePage.serializer(),
        )

    suspend fun sendMessage(
        t: ApiTarget,
        channelExtensionId: String,
        threadId: String,
        content: String,
        attachments: List<ProductInboundAttachment>,
        clientActionId: String,
    ): SubmitAck {
        val text = if (content.isBlank() && attachments.isNotEmpty()) ATTACHMENTS_ONLY_CONTENT else content
        return call(
            t,
            "POST",
            v2("channels", channelExtensionId, "messages"),
            body = buildJsonObject {
                put("client_action_id", clientActionId)
                put("thread_id", threadId)
                put("content", text)
                if (attachments.isNotEmpty()) {
                    put(
                        "attachments",
                        json.encodeToJsonElement(ListSerializer(ProductInboundAttachment.serializer()), attachments),
                    )
                }
            },
            deserializer = SubmitAck.serializer(),
        )
    }

    suspend fun cancelRun(t: ApiTarget, threadId: String, runId: String, reason: String?) {
        callElement(
            t,
            "POST",
            v2("threads", threadId, "runs", runId, "cancel"),
            body = buildJsonObject {
                put("client_action_id", newClientActionId())
                if (reason != null) put("reason", reason)
            },
        )
    }

    suspend fun retryRun(t: ApiTarget, threadId: String, runId: String) {
        callElement(
            t,
            "POST",
            v2("threads", threadId, "runs", runId, "retry"),
            body = buildJsonObject { put("client_action_id", newClientActionId()) },
        )
    }

    suspend fun resolveGate(
        t: ApiTarget,
        threadId: String,
        runId: String,
        gateRef: String,
        resolution: GateResolution,
        always: Boolean,
        feedback: String?,
    ) {
        callElement(
            t,
            "POST",
            v2("threads", threadId, "runs", runId, "gates", gateRef, "resolve"),
            body = buildJsonObject {
                put("client_action_id", newClientActionId())
                put("resolution", resolution.wireValue)
                // `always` only rides an approval; feedback only a decline.
                if (resolution == GateResolution.APPROVED) put("always", always)
                val trimmed = feedback?.trim().orEmpty()
                if (resolution == GateResolution.DECLINED && trimmed.isNotEmpty()) put("feedback", trimmed)
            },
        )
    }

    suspend fun commands(t: ApiTarget): CommandListResponse =
        call(t, "GET", v2("commands"), deserializer = CommandListResponse.serializer())

    suspend fun executeCommand(t: ApiTarget, threadId: String, text: String): CommandOutcomeResponse =
        call(
            t,
            "POST",
            v2("threads", threadId, "commands"),
            body = buildJsonObject { put("text", text) },
            deserializer = CommandOutcomeResponse.serializer(),
        )

    // ---------------------------------------------------------------- agent requests

    suspend fun agentRequests(t: ApiTarget): List<AgentRequestItem> {
        val element = callElement(t, "GET", listOf("api", "agent-requests"))
        val list = (element as? JsonObject)?.get("requests") as? JsonArray ?: return emptyList()
        return list.mapNotNull { (it as? JsonObject)?.let(::normalizeAgentRequest) }
            .map { decode(AgentRequestItem.serializer(), it) }
    }

    /**
     * `POST /api/agent-requests/{id}`: `{"action":"decline"}`, `{"action":"secret","value":…}` (or `"values":{…}`),
     * or `{"action":"link","environment_id":…,"access":…}` for machine-link requests.
     */
    suspend fun answerAgentRequest(
        t: ApiTarget,
        requestId: String,
        kind: String,
        value: String?,
        approve: Boolean,
        request: AgentRequestItem? = null,
    ) {
        val body = buildJsonObject {
            when {
                !approve -> put("action", "decline")
                kind == "environment_link" -> {
                    val envId = value?.takeIf { it.isNotBlank() } ?: request?.environmentId
                    if (envId.isNullOrBlank()) {
                        throw ZloError.Refused(
                            "missing_environment_id",
                            "This machine-link request has no target environment id; pair the machine first.",
                        )
                    }
                    put("action", "link")
                    put("environment_id", envId)
                    put("access", request?.access?.takeIf { it.isNotBlank() } ?: "operate")
                }
                else -> {
                    put("action", "secret")
                    val trimmed = value.orEmpty()
                    val parsedMap = if (request != null && request.fields.isNotEmpty() && trimmed.startsWith("{")) {
                        runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
                    } else {
                        null
                    }
                    if (parsedMap != null) {
                        put("values", parsedMap)
                    } else {
                        put("value", trimmed)
                    }
                }
            }
        }
        callElement(t, "POST", listOf("api", "agent-requests", requestId), body = body)
    }

    // ---------------------------------------------------------------- orchestration

    suspend fun providers(t: ApiTarget): ProviderCatalogResponse =
        call(t, "GET", v2("providers"), deserializer = ProviderCatalogResponse.serializer())

    suspend fun threadRoute(t: ApiTarget, threadId: String): ThreadRouteResponse =
        call(t, "GET", v2("threads", threadId, "route"), deserializer = ThreadRouteResponse.serializer())

    suspend fun setThreadRoute(t: ApiTarget, threadId: String, provider: String?, model: String?, effort: String?): ThreadRouteResponse =
        call(
            t,
            "POST",
            v2("threads", threadId, "route"),
            body = buildJsonObject {
                if (provider != null) put("provider", provider)
                if (model != null) put("model", model)
                if (effort != null) put("effort", effort)
            },
            deserializer = ThreadRouteResponse.serializer(),
        )

    suspend fun threadTasks(t: ApiTarget, threadId: String): ThreadTasksResponse =
        call(t, "GET", v2("threads", threadId, "tasks"), deserializer = ThreadTasksResponse.serializer())

    suspend fun cancelTask(t: ApiTarget, taskId: String, reason: String?) {
        callElement(
            t,
            "POST",
            v2("tasks", taskId, "cancel"),
            body = buildJsonObject { put("reason", reason ?: "cancelled from ZLO Mobile") },
        )
    }

    suspend fun threadQueue(t: ApiTarget, threadId: String): QueueDoc =
        call(t, "GET", v2("threads", threadId, "queue"), deserializer = QueueDoc.serializer())

    suspend fun mutateQueue(
        t: ApiTarget,
        threadId: String,
        action: String,
        itemId: String?,
        text: String?,
        beforeId: String?,
    ): QueueDoc =
        call(
            t,
            "POST",
            v2("threads", threadId, "queue"),
            body = buildJsonObject {
                put("action", action)
                if (itemId != null) put("item_id", itemId)
                if (text != null) put("text", text)
                if (beforeId != null) put("before_id", beforeId)
            },
            deserializer = QueueDoc.serializer(),
        )

    suspend fun lineage(t: ApiTarget, threadId: String): ThreadLineageResponse =
        call(t, "GET", v2("threads", threadId, "lineage"), deserializer = ThreadLineageResponse.serializer())

    suspend fun fork(t: ApiTarget, threadId: String, summary: Boolean, title: String?, provider: String?, model: String?): ForkResponse =
        call(
            t,
            "POST",
            v2("threads", threadId, "fork"),
            body = buildJsonObject {
                if (summary) put("summary", true)
                if (title != null) put("title", title)
                if (provider != null) put("provider", provider)
                if (model != null) put("model", model)
            },
            deserializer = ForkResponse.serializer(),
        )

    suspend fun createWorktree(t: ApiTarget, threadId: String): WorktreeResponse =
        call(
            t,
            "POST",
            v2("threads", threadId, "worktree"),
            body = buildJsonObject { put("action", "create") },
            deserializer = WorktreeResponse.serializer(),
        )

    suspend fun offload(t: ApiTarget, threadId: String, environment: String, task: String?): OffloadResponse =
        call(
            t,
            "POST",
            v2("threads", threadId, "offload"),
            body = buildJsonObject {
                put("environment", environment)
                if (task != null) put("task", task)
            },
            deserializer = OffloadResponse.serializer(),
        )

    // ---------------------------------------------------------------- thread move

    /** One part of a thread for another computer. A working thread is refused. */
    suspend fun moveExport(t: ApiTarget, threadId: String, part: Int): JsonObject =
        moveCall(t, v2("threads", threadId, "move", "export"), buildJsonObject { put("part", part) })

    /** One part of a thread arriving on this computer. */
    suspend fun moveImport(t: ApiTarget, request: JsonObject): JsonObject =
        moveCall(t, v2("thread-arrivals"), request)

    /** The thread now continues on another computer: marked moved and settled here. */
    suspend fun moveDone(t: ApiTarget, threadId: String, toEnvironmentId: String, toLabel: String, toThreadId: String) {
        moveCall(
            t,
            v2("threads", threadId, "move", "done"),
            buildJsonObject {
                put("to_environment_id", toEnvironmentId)
                put("to_label", toLabel)
                put("to_thread_id", toThreadId)
            },
        )
    }

    private suspend fun moveCall(t: ApiTarget, segments: List<String>, body: JsonObject): JsonObject =
        callElement(t, "POST", segments, body = body) as? JsonObject
            ?: throw ZloError.Decode("Unexpected response from ${TransportRules.hostOf(t.baseUrl)}.")

    suspend fun peerLinks(t: ApiTarget): List<PeerLinkSummary> =
        call(t, "GET", listOf("api", "peer-links"), deserializer = PeerLinksResponse.serializer()).links

    suspend fun goal(t: ApiTarget, threadId: String): ThreadGoalResponse =
        call(t, "GET", v2("threads", threadId, "goal"), deserializer = ThreadGoalResponse.serializer())

    suspend fun setGoal(t: ApiTarget, request: ThreadGoalSetRequest): ThreadGoalResponse {
        val encoded = json.encodeToJsonElement(ThreadGoalSetRequest.serializer(), request).jsonObject
        val body = JsonObject(encoded.filterKeys { it != "thread_id" })
        return call(t, "POST", v2("threads", request.threadId, "goal"), body = body, deserializer = ThreadGoalResponse.serializer())
    }

    // ---------------------------------------------------------------- git

    suspend fun gitStatus(t: ApiTarget, threadId: String): GitStatusView =
        call(t, "GET", v2("threads", threadId, "git"), query = listOf("view" to "status"), deserializer = GitStatusView.serializer())

    suspend fun gitDiff(t: ApiTarget, threadId: String, scope: GitDiffScope, path: String?): GitPatchView =
        call(
            t,
            "GET",
            v2("threads", threadId, "git"),
            query = listOf("view" to "diff", "scope" to scope.queryValue, "path" to path),
            deserializer = GitPatchView.serializer(),
        )

    suspend fun gitAction(t: ApiTarget, threadId: String, action: ThreadGitAction): GitChangeResult =
        call(t, "POST", v2("threads", threadId, "git"), body = gitActionBody(action), deserializer = GitChangeResult.serializer())

    // ---------------------------------------------------------------- plumbing

    /** An answer as it came: [tag] is its ETag. */
    class Raw(val status: Int, val body: ByteArray, val tag: String, val retryAfter: Int?)

    /**
     * One call as it is, for a caller with types of its own (`:blood`). [path] is already encoded; with
     * [have], the tag of what is held, an unchanged answer is a 304 without a body.
     */
    suspend fun raw(t: ApiTarget, method: String, path: String, kind: String, body: ByteArray, have: String, timeoutMillis: Long): Raw {
        require(path.startsWith("/api/")) { "not a path of the gateway" }
        val sent = if (method == "GET" || (method == "DELETE" && body.isEmpty())) null else body.toRequestBody(kind.ifEmpty { "application/json" }.toMediaType())
        val request = Request.Builder()
            .url(t.baseUrl.trimEnd('/') + path)
            .method(method, sent)
            .header("Accept", "application/json")
            .apply {
                if (have.isNotEmpty()) header("If-None-Match", have)
                if (!t.token.isNullOrEmpty()) header("Authorization", "Bearer ${t.token}")
            }
            .build()
        // The usual client waits 30 seconds; only what may take longer gets one of its own, on the same sockets.
        val client = if (timeoutMillis <= 30_000L) http else http.newBuilder().readTimeout(timeoutMillis, TimeUnit.MILLISECONDS).writeTimeout(timeoutMillis, TimeUnit.MILLISECONDS).build()
        val raw = try {
            client.newCall(request).await().use {
                Raw(it.code, it.body?.bytes() ?: ByteArray(0), it.header("ETag").orEmpty(), it.header("Retry-After")?.trim()?.toIntOrNull())
            }
        } catch (e: Throwable) {
            throw ZloErrors.from(e, request.url.host)
        }
        if (raw.status == 401) throw ZloErrors.fromStatus(401, "", null)
        return raw
    }

    private suspend fun <T> call(
        t: ApiTarget,
        method: String,
        segments: List<String>,
        query: List<Pair<String, String?>> = emptyList(),
        body: JsonElement? = null,
        timeoutMillis: Long? = null,
        deserializer: DeserializationStrategy<T>,
    ): T {
        val text = callText(t, method, segments, query, body, timeoutMillis).ifBlank { "null" }
        // Straight from the text into the type. Only a refusal said with a 200 needs the tree.
        if (REFUSAL.containsMatchIn(text)) (parse(text) as? JsonObject)?.let(ZloErrors::refusalOrNull)?.let { throw it }
        return try {
            json.decodeFromString(deserializer, text)
        } catch (e: Exception) {
            throw ZloError.Decode("Unexpected response: ${e.message?.take(160)}", e)
        }
    }

    private suspend fun callUnit(t: ApiTarget, method: String, segments: List<String>) {
        callElement(t, method, segments)
    }

    /**
     * Executes one request and returns its JSON (or [JsonNull] for an empty body).
     * Non-2xx → [ZloErrors.fromStatus]; HTTP 200 `{"ok":false}` → [ZloError.Refused].
     */
    internal suspend fun callElement(
        t: ApiTarget,
        method: String,
        segments: List<String>,
        query: List<Pair<String, String?>> = emptyList(),
        body: JsonElement? = null,
        timeoutMillis: Long? = null,
    ): JsonElement {
        val text = callText(t, method, segments, query, body, timeoutMillis)
        if (text.isBlank()) return JsonNull
        val element = parse(text)
        if (element is JsonObject) ZloErrors.refusalOrNull(element)?.let { throw it }
        return element
    }

    private fun parse(text: String): JsonElement = try {
        json.parseToJsonElement(text)
    } catch (e: Exception) {
        throw ZloError.Decode("Unexpected response.", e)
    }

    private suspend fun callText(
        t: ApiTarget,
        method: String,
        segments: List<String>,
        query: List<Pair<String, String?>>,
        body: JsonElement?,
        timeoutMillis: Long?,
    ): String {
        val url = buildUrl(t.baseUrl, segments, query)
        val requestBody: RequestBody? = when {
            body != null -> body.toString().toRequestBody(JSON_MEDIA)
            method == "POST" || method == "PUT" -> "{}".toRequestBody(JSON_MEDIA)
            else -> null
        }
        val request = Request.Builder()
            .url(url)
            .method(method, requestBody)
            .header("Accept", "application/json")
            .apply { if (!t.token.isNullOrEmpty()) header("Authorization", "Bearer ${t.token}") }
            .build()
        val host = url.host
        val (status, text, retryAfter) = try {
            val call = http.newCall(request)
            if (timeoutMillis != null) call.timeout().timeout(timeoutMillis, TimeUnit.MILLISECONDS)
            call.await().use { response ->
                Triple(response.code, response.body?.string().orEmpty(), response.header("Retry-After"))
            }
        } catch (e: Throwable) {
            throw ZloErrors.from(e, host)
        }
        if (status !in 200..299) throw ZloErrors.fromStatus(status, text, retryAfter)
        return text
    }

    private fun <T> decode(deserializer: DeserializationStrategy<T>, element: JsonElement): T =
        try {
            json.decodeFromJsonElement(deserializer, element)
        } catch (e: Exception) {
            throw ZloError.Decode("Unexpected response: ${e.message?.take(160)}", e)
        }

    companion object {
        const val DESCRIPTOR_TIMEOUT_MS = 8_000L
        private val REFUSAL = Regex("\"ok\"\\s*:\\s*false")
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun newClientActionId(): String = UUID.randomUUID().toString()

        /** Every field explicitly: [ZloJson] skips defaults, and the server wants `os` + `app_version`. */
        internal fun pairClientJson(client: PairClient): JsonObject = buildJsonObject {
            put("label", client.label)
            put("os", client.os)
            put("app_version", client.appVersion)
        }

        internal fun v2(vararg segments: String): List<String> = listOf("api", "webchat", "v2") + segments

        /** Every dynamic id is one percent-encoded path segment (ids are opaque). */
        fun buildUrl(baseUrl: String, segments: List<String>, query: List<Pair<String, String?>> = emptyList()): HttpUrl {
            val builder = baseUrl.trimEnd('/').toHttpUrl().newBuilder()
            segments.forEach { builder.addPathSegment(it) }
            query.forEach { (k, v) -> if (v != null) builder.addQueryParameter(k, v) }
            return builder.build()
        }

        internal fun gitActionBody(action: ThreadGitAction): JsonObject = buildJsonObject {
            when (action) {
                is ThreadGitAction.Stage -> {
                    put("action", "stage")
                    put("paths", buildJsonArray { action.paths.forEach { add(JsonPrimitive(it)) } })
                }
                is ThreadGitAction.Unstage -> {
                    put("action", "unstage")
                    put("paths", buildJsonArray { action.paths.forEach { add(JsonPrimitive(it)) } })
                }
                is ThreadGitAction.Discard -> {
                    put("action", "discard")
                    put("path", action.path)
                }
                ThreadGitAction.UndoTurn -> put("action", "undo_turn")
                ThreadGitAction.KeepTurn -> put("action", "keep_turn")
            }
        }

        /** ZLO's `AgentRequestView` (`request_id`, `reason`, `environment_id`, `access`, `fields`) → [AgentRequestItem]. */
        internal fun normalizeAgentRequest(obj: JsonObject): JsonObject {
            val out = obj.toMutableMap()
            if (out["id"] == null) obj["request_id"]?.let { out["id"] = it }
            if (out["prompt"] == null) obj["reason"]?.let { out["prompt"] = it }
            if (out["title"] == null) obj["thread_title"]?.let { out["title"] = it }
            if (out["hint"] == null) obj["placeholder"]?.let { out["hint"] = it }
            val rawFields = obj["fields"] as? JsonArray
            if (rawFields != null) {
                val names = rawFields.mapNotNull { el ->
                    when (el) {
                        is JsonPrimitive -> el.contentOrNull
                        is JsonObject -> el.str("name") ?: el.str("label") ?: el.str("key")
                        else -> null
                    }
                }
                out["fields"] = buildJsonArray { names.forEach { add(JsonPrimitive(it)) } }
            }
            (obj["created_at"] as? JsonPrimitive)?.let { p ->
                if (!p.isString) out["created_at"] = JsonPrimitive(p.contentOrNull ?: "")
            }
            out.remove("expires_at")
            return JsonObject(out)
        }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    }
}

/** Suspends on an OkHttp call; cancelling the coroutine cancels the call immediately. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(
        object : Callback {
            override fun onResponse(call: Call, response: Response) {
                cont.resume(response) { _, _, _ -> response.close() }
            }

            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(e)
            }
        },
    )
}
