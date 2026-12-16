package com.zlo.mobile.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class InboxState {
    @SerialName("pinned")
    PINNED,

    @SerialName("inbox")
    INBOX,

    @SerialName("working")
    WORKING,

    @SerialName("snoozed")
    SNOOZED,

    @SerialName("settled")
    SETTLED,

    UNKNOWN,
}

@Serializable
enum class InboxStatus {
    @SerialName("needs_input")
    NEEDS_INPUT,

    @SerialName("working")
    WORKING,

    @SerialName("background")
    BACKGROUND,

    @SerialName("limited")
    LIMITED,

    @SerialName("interrupted")
    INTERRUPTED,

    @SerialName("failed")
    FAILED,

    @SerialName("stopped")
    STOPPED,

    @SerialName("woke")
    WOKE,

    @SerialName("done")
    DONE,

    UNKNOWN,
}

@Serializable
data class InboxEngine(
    @SerialName("runtime_id") val runtimeId: String = "",
    val provider: String? = null,
    val model: String? = null,
) {
    val displayLabel: String
        get() = model?.takeIf { it.isNotBlank() }
            ?: provider?.takeIf { it.isNotBlank() }
            ?: runtimeId.ifBlank { "Agent" }
}

@Serializable
data class InboxRow(
    @SerialName("thread_id") val threadId: String,
    val title: String? = null,
    @SerialName("profile_id") val profileId: String = "default",
    val state: InboxState = InboxState.INBOX,
    val status: InboxStatus? = null,
    val engines: List<InboxEngine> = emptyList(),
    @SerialName("last_activity_at") val lastActivityAt: Long = 0L,
    @SerialName("snooze_until") val snoozeUntil: Long? = null,
    @SerialName("settled_at") val settledAt: Long? = null,
    @SerialName("limit_reset_at") val limitResetAt: Long? = null,
    @SerialName("working_since") val workingSince: Long? = null,
    @SerialName("parent_thread_id") val parentThreadId: String? = null,
    /** Set on a side chat: the thread it was opened beside. Absent from older servers. */
    @SerialName("side_chat_of") val sideChatOf: String? = null,
    val automation: Boolean = false,
    @SerialName("title_pending") val titlePending: Boolean = false,
    val imported: String? = null,
    @SerialName("worktree_branch") val worktreeBranch: String? = null,
    /** Set once the thread was sent to another computer: it continues there and is closed here. */
    @SerialName("moved_to") val movedTo: InboxMovedTo? = null,
) {
    val displayTitle: String
        get() = title?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (titlePending) "Generating title…" else "New thread"

    val isLiveWorking: Boolean
        get() = status == InboxStatus.WORKING || status == InboxStatus.BACKGROUND

    val isNeedsInput: Boolean
        get() = status == InboxStatus.NEEDS_INPUT
}

/** Where a moved thread continues: the computer and the thread's id there. */
@Serializable
data class InboxMovedTo(
    @SerialName("environment_id") val environmentId: String = "",
    val label: String = "",
    @SerialName("thread_id") val threadId: String = "",
)

@Serializable
data class InboxProfile(
    @SerialName("profile_id") val profileId: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("git_branch") val gitBranch: String? = null,
    @SerialName("last_used_at") val lastUsedAt: Long? = null,
    val folder: String? = null,
    @SerialName("icon_revision") val iconRevision: String? = null,
    val section: String? = null,
)

@Serializable
data class InboxListResponse(
    val rows: List<InboxRow> = emptyList(),
    val profiles: List<InboxProfile> = emptyList(),
    @SerialName("last_used_profile_id") val lastUsedProfileId: String? = null,
)

@Serializable
enum class InboxAction {
    @SerialName("pin")
    PIN,

    @SerialName("unpin")
    UNPIN,

    @SerialName("snooze")
    SNOOZE,

    @SerialName("wake")
    WAKE,

    @SerialName("settle")
    SETTLE,

    @SerialName("unsettle")
    UNSETTLE,

    @SerialName("visit")
    VISIT,
}

@Serializable
data class InboxMutationRequest(
    @SerialName("thread_id") val threadId: String,
    val action: InboxAction,
    val until: Long? = null,
)

@Serializable
data class InboxChangedEvent(
    val kind: String = "",
    @SerialName("thread_ids") val threadIds: List<String> = emptyList(),
)

@Serializable
data class ProfileInfo(
    @SerialName("profile_id") val profileId: String,
    @SerialName("display_name") val displayName: String,
    val section: String? = null,
    val soul: String = "",
    @SerialName("default_provider") val defaultProvider: String? = null,
    @SerialName("default_model") val defaultModel: String? = null,
    @SerialName("working_folder") val workingFolder: String? = null,
    @SerialName("effective_folder") val effectiveFolder: String = "",
    @SerialName("git_branch") val gitBranch: String? = null,
    @SerialName("is_default") val isDefault: Boolean = false,
    @SerialName("thread_count") val threadCount: Long = 0L,
    @SerialName("last_used_at") val lastUsedAt: Long? = null,
    @SerialName("approval_mode") val approvalMode: String? = null,
)

@Serializable
data class ProfileListResponse(
    val profiles: List<ProfileInfo> = emptyList(),
    @SerialName("last_used_profile_id") val lastUsedProfileId: String? = null,
)

@Serializable
data class ProfileIcon(
    val mime: String,
    @SerialName("data_base64") val dataBase64: String,
    val revision: String,
)

@Serializable
data class ProfileThreadCreateRequest(
    @SerialName("profile_id") val profileId: String,
    @SerialName("client_action_id") val clientActionId: String? = null,
)

@Serializable
data class ProfileThreadCreateResponse(
    @SerialName("thread_id") val threadId: String,
    @SerialName("profile_id") val profileId: String,
)

@Serializable
enum class GoalStatus {
    @SerialName("active")
    ACTIVE,

    @SerialName("paused")
    PAUSED,

    @SerialName("done")
    DONE,

    UNKNOWN,
}

@Serializable
enum class GoalCheckStatus {
    @SerialName("not_run")
    NOT_RUN,

    @SerialName("pending")
    PENDING,

    @SerialName("awaiting_approval")
    AWAITING_APPROVAL,

    @SerialName("running")
    RUNNING,

    @SerialName("passed")
    PASSED,

    @SerialName("failed")
    FAILED,

    @SerialName("needs_you")
    NEEDS_YOU,

    @SerialName("stopped")
    STOPPED,

    UNKNOWN,
}

@Serializable
data class GoalCheckRecord(
    val revision: Long = 0L,
    val command: String = "",
    @SerialName("max_attempts") val maxAttempts: Int = 5,
    @SerialName("timeout_secs") val timeoutSecs: Long = 120L,
    val status: GoalCheckStatus = GoalCheckStatus.NOT_RUN,
    val attempts: Int = 0,
    @SerialName("exit_code") val exitCode: Long? = null,
    @SerialName("output_tail") val outputTail: String? = null,
    @SerialName("ran_at") val ranAt: Long? = null,
)

@Serializable
data class GoalRecord(
    val objective: String,
    val status: GoalStatus = GoalStatus.ACTIVE,
    @SerialName("updated_at") val updatedAt: Long = 0L,
    val check: GoalCheckRecord? = null,
)

@Serializable
data class ThreadGoalResponse(
    @SerialName("thread_id") val threadId: String,
    val goal: GoalRecord? = null,
)

@Serializable
data class GoalCheckSpec(
    val command: String,
    @SerialName("max_attempts") val maxAttempts: Int? = null,
    @SerialName("timeout_secs") val timeoutSecs: Long? = null,
)

@Serializable
data class ThreadGoalSetRequest(
    @SerialName("thread_id") val threadId: String,
    val objective: String? = null,
    val status: GoalStatus? = null,
    val check: GoalCheckSpec? = null,
    @SerialName("clear_check") val clearCheck: Boolean? = null,
    @SerialName("check_action") val checkAction: String? = null,
    @SerialName("check_revision") val checkRevision: Long? = null,
)

@Serializable
data class HistorySearchHit(
    @SerialName("thread_id") val threadId: String = "",
    val title: String? = null,
    val snippet: String? = null,
    @SerialName("profile_id") val profileId: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class HistorySearchResponse(
    val hits: List<HistorySearchHit> = emptyList(),
    val results: List<HistorySearchHit> = emptyList(),
) {
    val allHits: List<HistorySearchHit>
        get() = hits.ifEmpty { results }
}
