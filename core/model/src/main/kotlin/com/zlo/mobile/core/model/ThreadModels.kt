package com.zlo.mobile.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

const val ATTACHMENTS_ONLY_CONTENT = "__ironclaw_attachments_only_v1__"

@Serializable
data class AttachmentLimits(
    val accept: List<String> = emptyList(),
    @SerialName("max_count") val maxCount: Int = 10,
    @SerialName("max_file_bytes") val maxFileBytes: Long = 10L * 1024L * 1024L,
    @SerialName("max_total_bytes") val maxTotalBytes: Long = 10L * 1024L * 1024L,
)

@Serializable
data class SessionInfo(
    @SerialName("tenant_id") val tenantId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("session_channel_extension_id") val sessionChannelExtensionId: String? = null,
    val capabilities: JsonObject? = null,
    val features: JsonObject? = null,
    val attachments: AttachmentLimits = AttachmentLimits(),
)

@Serializable
data class AttachmentView(
    val id: String,
    @SerialName("mime_type") val mimeType: String = "",
    val filename: String? = null,
    @SerialName("size_bytes") val sizeBytes: Long? = null,
    @SerialName("storage_key") val storageKey: String? = null,
)

@Serializable
data class ProductInboundAttachment(
    @SerialName("mime_type") val mimeType: String,
    val filename: String? = null,
    @SerialName("data_base64") val dataBase64: String,
)

@Serializable
data class ThreadSummary(
    @SerialName("thread_id") val threadId: String,
    val title: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("metadata_json") val metadataJson: String? = null,
) {
    val displayTitle: String
        get() = title?.trim()?.takeIf { it.isNotEmpty() } ?: "New thread"
}

@Serializable
enum class MessageKind {
    @SerialName("user")
    USER,

    @SerialName("assistant")
    ASSISTANT,

    @SerialName("system")
    SYSTEM,

    @SerialName("summary")
    SUMMARY,

    @SerialName("checkpoint_reference")
    CHECKPOINT_REFERENCE,

    @SerialName("tool_result_reference")
    TOOL_RESULT_REFERENCE,

    @SerialName("capability_display_preview")
    CAPABILITY_DISPLAY_PREVIEW,

    OTHER,
}

@Serializable
enum class MessageStatus {
    @SerialName("accepted")
    ACCEPTED,

    @SerialName("queued")
    QUEUED,

    @SerialName("submitted")
    SUBMITTED,

    @SerialName("rejected_busy")
    REJECTED_BUSY,

    @SerialName("deferred_busy")
    DEFERRED_BUSY,

    @SerialName("draft")
    DRAFT,

    @SerialName("finalized")
    FINALIZED,

    @SerialName("interrupted")
    INTERRUPTED,

    @SerialName("superseded")
    SUPERSEDED,

    @SerialName("redacted")
    REDACTED,

    OTHER,
}

@Serializable
data class SteerAnnotation(
    val id: String = "",
    val state: String = "",
    @SerialName("waiting_to_be_read") val waitingToBeRead: Boolean = false,
)

@Serializable
data class SteerNoticeView(
    @SerialName("steer_id") val steerId: String = "",
    val title: String = "",
    val text: String = "",
    val content: String = "",
)

@Serializable
data class TimelineSteerMark(
    @SerialName("message_id") val messageId: String,
    val steer: SteerAnnotation? = null,
    val notices: List<SteerNoticeView> = emptyList(),
)

@Serializable
data class TimelineMessage(
    @SerialName("message_id") val messageId: String,
    val sequence: Long = 0L,
    val kind: MessageKind = MessageKind.OTHER,
    val status: MessageStatus = MessageStatus.OTHER,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("turn_run_id") val turnRunId: String? = null,
    val content: String? = null,
    val attachments: List<AttachmentView> = emptyList(),
    val steer: SteerAnnotation? = null,
    @SerialName("steer_notices") val steerNotices: List<SteerNoticeView> = emptyList(),
    @SerialName("steer_id") val steerId: String? = null,
    val commentary: Boolean = false,
) {
    val isVisibleInTranscript: Boolean
        get() = status != MessageStatus.SUPERSEDED && when (kind) {
            MessageKind.USER, MessageKind.ASSISTANT, MessageKind.SYSTEM -> {
                attachments.isNotEmpty() || !content.isNullOrBlank()
            }
            MessageKind.CAPABILITY_DISPLAY_PREVIEW -> !content.isNullOrBlank()
            else -> false
        }
}

@Serializable
data class TimelinePage(
    val thread: ThreadSummary,
    val messages: List<TimelineMessage> = emptyList(),
    @SerialName("next_cursor") val nextCursor: String? = null,
    @SerialName("steer_marks") val steerMarks: List<TimelineSteerMark> = emptyList(),
)

@Serializable
data class CapabilityPreviewPayload(
    @SerialName("capability_id") val capabilityId: String = "",
    @SerialName("input_summary") val inputSummary: String? = null,
    @SerialName("output_preview") val outputPreview: String? = null,
    @SerialName("output_kind") val outputKind: String? = null,
    @SerialName("invocation_id") val invocationId: String? = null,
    val status: String? = null,
    val summary: String? = null,
    @SerialName("error_kind") val errorKind: String? = null,
)

@Serializable
enum class SubmitDelivery {
    @SerialName("started")
    STARTED,

    @SerialName("steered")
    STEERED,

    @SerialName("queued")
    QUEUED,

    @SerialName("restarted")
    RESTARTED,

    OTHER,
}

enum class LandedDelivery {
    STARTED,
    STEERED,
    STEERED_WAITING,
    QUEUED,
    REFUSED,
    UNCONFIRMED,
}

@Serializable
data class SubmitAck(
    val outcome: String? = null,
    @SerialName("thread_id") val threadId: String? = null,
    @SerialName("run_id") val runId: String? = null,
    val status: String? = null,
    val notice: String? = null,
    @SerialName("active_run_id") val activeRunId: String? = null,
    val delivery: SubmitDelivery? = null,
    @SerialName("steer_id") val steerId: String? = null,
    @SerialName("queued_id") val queuedId: String? = null,
    @SerialName("waiting_for_turn") val waitingForTurn: Boolean = false,
) {
    fun landed(): LandedDelivery {
        if (outcome == "rejected_busy") return LandedDelivery.REFUSED
        return when (delivery) {
            SubmitDelivery.STEERED -> {
                if (waitingForTurn) LandedDelivery.STEERED_WAITING else LandedDelivery.STEERED
            }
            SubmitDelivery.QUEUED -> LandedDelivery.QUEUED
            SubmitDelivery.STARTED, SubmitDelivery.RESTARTED -> LandedDelivery.STARTED
            SubmitDelivery.OTHER, null -> {
                if (outcome == "deferred_busy") LandedDelivery.UNCONFIRMED else LandedDelivery.STARTED
            }
        }
    }
}

enum class GateResolution(val wireValue: String) {
    APPROVED("approved"),
    DECLINED("declined"),
    CREDENTIAL_PROVIDED("credential_provided"),
}

@Serializable
data class GateDetailItem(
    val label: String = "",
    val value: String = "",
)

@Serializable
data class GatePromptView(
    @SerialName("turn_run_id") val turnRunId: String = "",
    @SerialName("gate_ref") val gateRef: String = "",
    @SerialName("gate_kind") val gateKind: String? = null,
    val title: String = "Approval required",
    val summary: String? = null,
    @SerialName("capability_id") val capabilityId: String? = null,
    @SerialName("allow_always") val allowAlways: Boolean = false,
    val details: List<GateDetailItem> = emptyList(),
)

@Serializable
data class ProgressUpdateView(
    @SerialName("turn_run_id") val turnRunId: String = "",
    val summary: String? = null,
    val text: String? = null,
    val delta: String? = null,
)

@Serializable
data class FinalReplyView(
    @SerialName("turn_run_id") val turnRunId: String = "",
    val text: String = "",
    @SerialName("generated_at") val generatedAt: String? = null,
)

@Serializable
data class CapabilityActivityView(
    @SerialName("turn_run_id") val turnRunId: String = "",
    @SerialName("invocation_id") val invocationId: String? = null,
    @SerialName("capability_id") val capabilityId: String = "",
    val status: String = "",
    val summary: String? = null,
    @SerialName("input_summary") val inputSummary: String? = null,
    @SerialName("output_preview") val outputPreview: String? = null,
)

@Serializable
data class AgentRequestItem(
    val id: String,
    val kind: String = "secret",
    @SerialName("thread_id") val threadId: String? = null,
    val title: String? = null,
    val prompt: String? = null,
    val label: String? = null,
    val hint: String? = null,
    val status: String = "pending",
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("environment_id") val environmentId: String? = null,
    val access: String? = null,
    val fields: List<String> = emptyList(),
)

@Serializable
data class AgentRequestsResponse(
    val requests: List<AgentRequestItem> = emptyList(),
)

enum class StreamStatus {
    CONNECTING,
    LIVE,
    RECONNECTING,
    POLLING_FALLBACK,
    CLOSED,
}

sealed interface ThreadStreamEvent {
    data class StatusChanged(
        val status: StreamStatus,
        val attempt: Int = 0,
        val delaySeconds: Int = 0,
        val reason: String? = null,
    ) : ThreadStreamEvent

    data class Frame(
        val cursor: String?,
        val type: String,
        val rawPayload: JsonObject,
        val progress: ProgressUpdateView? = null,
        val activity: CapabilityActivityView? = null,
        val gate: GatePromptView? = null,
        val finalReply: FinalReplyView? = null,
        val ack: SubmitAck? = null,
    ) : ThreadStreamEvent
}

sealed interface InboxStreamEvent {
    data class StatusChanged(
        val status: StreamStatus,
        val attempt: Int = 0,
        val delaySeconds: Int = 0,
        val reason: String? = null,
    ) : InboxStreamEvent

    /** [mission] is what Mission Control's stream said, where that is the one that is read. */
    data class Changed(val threadIds: List<String>, val mission: MissionHintEvent? = null) : InboxStreamEvent
    data object Unsupported : InboxStreamEvent
    data class Closed(val reason: String) : InboxStreamEvent
}

@Serializable
data class CommandDescriptor(
    val name: String = "",
    val description: String = "",
    val usage: String? = null,
)

@Serializable
data class CommandListResponse(
    val commands: List<CommandDescriptor> = emptyList(),
)

@Serializable
data class CommandOutcomeResponse(
    val command: String = "",
    val result: JsonElement? = null,
    val rejection: JsonElement? = null,
    val effect: JsonElement? = null,
)
