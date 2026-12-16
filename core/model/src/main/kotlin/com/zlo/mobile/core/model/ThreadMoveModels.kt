package com.zlo.mobile.core.model

/**
 * One "Continue on <computer>" send, as every screen sees it. The thread's rows stay on
 * the computer it left, which marks it moved and takes no more messages for it.
 */
sealed interface ThreadMoveState {
    val threadId: String
    val title: String
    val toEnvironmentId: String
    val toLabel: String

    data class Sending(
        override val threadId: String,
        override val title: String,
        override val toEnvironmentId: String,
        override val toLabel: String,
    ) : ThreadMoveState

    data class Failed(
        override val threadId: String,
        override val title: String,
        override val toEnvironmentId: String,
        override val toLabel: String,
        val why: String,
    ) : ThreadMoveState

    /** The thread is whole on the other computer as [arrivedThreadId]. */
    data class Arrived(
        override val threadId: String,
        override val title: String,
        override val toEnvironmentId: String,
        override val toLabel: String,
        val arrivedThreadId: String,
    ) : ThreadMoveState
}

object ThreadMoves {
    /** Why [row] can't be sent now, or null. The computer refuses the same threads. */
    fun blocker(row: InboxRow): String? = when (row.status) {
        InboxStatus.WORKING -> "Available once this turn ends"
        InboxStatus.NEEDS_INPUT -> "Available once you answer it"
        InboxStatus.BACKGROUND -> "Available once its subagents finish"
        else -> null
    }

    /**
     * The saved computer a moved thread continues on. A desktop names its own computer
     * `this-mac` when it carries a thread there, so the name is the fallback.
     */
    fun savedTarget(movedTo: InboxMovedTo, environments: List<SavedEnvironment>, activeId: String?): SavedEnvironment? =
        environments.firstOrNull { it.environmentId == movedTo.environmentId }
            ?: environments.firstOrNull {
                it.environmentId != activeId && movedTo.label.isNotBlank() && it.label.equals(movedTo.label, ignoreCase = true)
            }
}
