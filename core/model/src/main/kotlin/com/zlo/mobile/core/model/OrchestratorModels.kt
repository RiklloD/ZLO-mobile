package com.zlo.mobile.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class TaskStatus {
    @SerialName("starting")
    STARTING,

    @SerialName("running")
    RUNNING,

    @SerialName("waiting")
    WAITING,

    @SerialName("waiting_children")
    WAITING_CHILDREN,

    @SerialName("completed")
    COMPLETED,

    @SerialName("failed")
    FAILED,

    @SerialName("cancelled")
    CANCELLED,

    @SerialName("interrupted")
    INTERRUPTED,

    UNKNOWN,
    ;

    val isLive: Boolean
        get() = this == STARTING || this == RUNNING || this == WAITING || this == WAITING_CHILDREN

    val label: String
        get() = when (this) {
            STARTING -> "Starting"
            RUNNING -> "Running"
            WAITING -> "Waiting for limit"
            WAITING_CHILDREN -> "Waiting on subagents"
            COMPLETED -> "Done"
            FAILED -> "Failed"
            CANCELLED -> "Cancelled"
            INTERRUPTED -> "Interrupted"
            UNKNOWN -> "Unknown"
        }
}

@Serializable
data class TaskProgress(
    val lastTool: String? = null,
    val latestOutput: String? = null,
    val running: Boolean = false,
    val toolCount: Int = 0,
    val silentSeconds: Long = 0L,
    val lastActivityAt: Long? = null,
)

@Serializable
data class TaskView(
    val taskId: String,
    val title: String = "",
    val status: TaskStatus = TaskStatus.UNKNOWN,
    val runtime: String = "",
    val provider: String? = null,
    val model: String? = null,
    val role: String? = null,
    val parentThreadId: String = "",
    val childThreadId: String? = null,
    val createdAt: Long = 0L,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val durationSeconds: Double? = null,
    val summary: String? = null,
    val error: String? = null,
    val limitResetAt: Long? = null,
    val cancelRequested: Boolean = false,
    val pendingChildren: Int = 0,
    val parentRunId: String? = null,
    val progress: TaskProgress? = null,
) {
    val engineLabel: String
        get() = when {
            !provider.isNullOrBlank() && !model.isNullOrBlank() -> "$provider · $model"
            !model.isNullOrBlank() -> model
            !provider.isNullOrBlank() -> provider
            else -> runtime.ifBlank { "Subagent" }
        }
}

@Serializable
data class ThreadTasksResponse(
    val tasks: List<TaskView> = emptyList(),
)

@Serializable
enum class HoldReason {
    @SerialName("stopped")
    STOPPED,

    @SerialName("cancelled")
    CANCELLED,

    @SerialName("user")
    USER,

    @SerialName("interrupted")
    INTERRUPTED,

    UNKNOWN,
}

@Serializable
enum class QueueItemKind {
    @SerialName("message")
    MESSAGE,

    @SerialName("recovered_steer")
    RECOVERED_STEER,

    @SerialName("deferred_steer")
    DEFERRED_STEER,

    OTHER,
}

@Serializable
data class QueueItem(
    val id: String,
    val text: String = "",
    val position: Double = 0.0,
    val status: String = "",
    val createdAt: Long = 0L,
    val kind: QueueItemKind = QueueItemKind.MESSAGE,
    val steerRun: String? = null,
) {
    val isSending: Boolean get() = status == "sending"
}

@Serializable
data class QueueDoc(
    val threadId: String? = null,
    val held: Boolean = false,
    val holdReason: HoldReason? = null,
    val items: List<QueueItem> = emptyList(),
    val queuedId: String? = null,
    val runtime: String? = null,
    val running: Boolean = false,
    val activeRunId: String? = null,
    val compacting: Boolean = false,
    val delivery: String? = null,
) {
    /**
     * Threads on a CLI provider (`runtime != "ironclaw"`) run off IronClaw's
     * native SSE loop; when running, poll timeline/queue/tasks while foregrounded.
     */
    val isExternalRun: Boolean
        get() = running && runtime != null && runtime != "ironclaw"
}

@Serializable
data class ProviderInfo(
    val provider: String,
    val name: String = provider,
    val runtime: String = provider,
    val authenticated: Boolean = false,
    val models: List<String> = emptyList(),
    val efforts: List<String> = emptyList(),
    val modelEfforts: Map<String, List<String>> = emptyMap(),
    val worktrees: Boolean = false,
) {
    fun effortsForModel(model: String?): List<String> {
        if (model != null) {
            modelEfforts[model]?.let { return it }
        }
        return efforts
    }
}

@Serializable
data class HiddenModelRef(
    val provider: String,
    val model: String,
)

@Serializable
data class ModelPickerPrefs(
    val favorites: List<HiddenModelRef> = emptyList(),
    val hiddenModels: List<HiddenModelRef> = emptyList(),
    val hiddenProviders: List<String> = emptyList(),
)

@Serializable
data class ProviderCatalogResponse(
    val providers: List<ProviderInfo> = emptyList(),
    val idleCompact: Boolean = false,
    val picker: ModelPickerPrefs? = null,
)

@Serializable
data class ThreadRouteResponse(
    val threadId: String? = null,
    val runtime: String? = null,
    val provider: String? = null,
    val model: String? = null,
    val effort: String? = null,
    val fresh: Boolean = false,
    val providers: List<ProviderInfo> = emptyList(),
)

@Serializable
data class ThreadRouteSetRequest(
    @SerialName("thread_id") val threadId: String,
    val provider: String? = null,
    val model: String? = null,
    val effort: String? = null,
)

@Serializable
data class LineageLink(
    val threadId: String = "",
    val title: String? = null,
    val run: Int? = null,
)

@Serializable
data class ThreadLineageResponse(
    val threadId: String = "",
    val delegatedFrom: LineageLink? = null,
    val forkedFrom: LineageLink? = null,
    val forks: List<LineageLink> = emptyList(),
    val mergesIn: List<LineageLink> = emptyList(),
    val mergesOut: List<LineageLink> = emptyList(),
)

@Serializable
data class ForkResponse(
    val ok: Boolean = true,
    val threadId: String? = null,
    val error: String? = null,
    val message: String? = null,
)

@Serializable
data class WorktreeResponse(
    val ok: Boolean = true,
    val branch: String? = null,
    val path: String? = null,
    val error: String? = null,
    val message: String? = null,
)

@Serializable
data class OffloadResponse(
    val ok: Boolean = true,
    val taskId: String? = null,
    val steered: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)
