package com.zlo.mobile.feature.inbox.state

import com.zlo.mobile.core.model.InboxAction
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.ZloRepository
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.RowPatch
import com.zlo.mobile.feature.inbox.domain.SnoozeOption
import com.zlo.mobile.feature.inbox.domain.SnoozeTimes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ThreadAction {
    data object Pin : ThreadAction
    data object Unpin : ThreadAction
    data class Snooze(val option: SnoozeOption) : ThreadAction
    data object Wake : ThreadAction
    data object Settle : ThreadAction
    data object Unsettle : ThreadAction
    data object MarkRead : ThreadAction
    data object Delete : ThreadAction
}

/** [restore] is where the row sat before, so Undo puts it straight back there on screen. */
data class UndoSpec(val threadId: String, val action: ThreadAction, val restore: InboxState? = null)

/** A snackbar message, optionally with an Undo that applies [undo]. */
data class InboxMessage(
    val text: String,
    val undo: UndoSpec? = null,
    val isError: Boolean = false,
)

/**
 * Applies inbox mutations optimistically: the row moves on screen at once via a
 * [RowPatch], the server call runs, and the patch is dropped once the repository
 * snapshot reflects the change (or rolled back with an error message on failure).
 */
class ThreadActionsController(
    private val scope: CoroutineScope,
    private val repository: ZloRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _patches = MutableStateFlow<Map<String, RowPatch>>(emptyMap())
    val patches: StateFlow<Map<String, RowPatch>> = _patches.asStateFlow()

    private val _messages = Channel<InboxMessage>(Channel.BUFFERED)
    val messages: Flow<InboxMessage> = _messages.receiveAsFlow()

    /** Call on every server snapshot so stale optimistic patches don't mask later changes. */
    fun onSnapshot(rows: List<InboxRow>) {
        _patches.update { InboxOrganizer.prunePatches(rows, it) }
    }

    fun perform(row: InboxRow, action: ThreadAction, announce: Boolean = true, restore: InboxState? = null) {
        val threadId = row.threadId
        val now = clock()
        val (patch, request) = when (action) {
            ThreadAction.Pin -> RowPatch(state = InboxState.PINNED) to Req(InboxAction.PIN)
            ThreadAction.Unpin -> RowPatch(state = InboxState.INBOX) to Req(InboxAction.UNPIN)
            is ThreadAction.Snooze -> {
                val until = SnoozeTimes.wakeAt(action.option, now)
                RowPatch(state = InboxState.SNOOZED, snoozeUntil = until) to Req(InboxAction.SNOOZE, until)
            }
            ThreadAction.Wake -> RowPatch(state = InboxState.INBOX) to Req(InboxAction.WAKE)
            ThreadAction.Settle -> RowPatch(state = InboxState.SETTLED) to Req(InboxAction.SETTLE)
            ThreadAction.Unsettle -> RowPatch(state = restore ?: InboxState.INBOX) to Req(InboxAction.UNSETTLE)
            ThreadAction.MarkRead -> RowPatch(markRead = true) to Req(InboxAction.VISIT)
            ThreadAction.Delete -> RowPatch(deleted = true) to null
        }
        _patches.update { it + (threadId to patch) }

        scope.launch {
            // Leaving the screen must not cancel a change the person already saw happen.
            val result: Result<InboxListResponse?> = withContext(NonCancellable) {
                if (request == null) {
                    repository.deleteThread(threadId).map { null }
                } else {
                    repository.mutateInbox(threadId, request.action, request.until).map { it }
                }
            }
            result.fold(
                onSuccess = { response ->
                    val reflected = response != null && isReflected(response, threadId, patch)
                    if (!reflected) repository.refreshInbox()
                    _patches.update { current ->
                        if (current[threadId] == patch) current - threadId else current
                    }
                    if (announce) successMessage(row, action)?.let { _messages.trySend(it) }
                },
                onFailure = { e ->
                    _patches.update { current ->
                        if (current[threadId] == patch) current - threadId else current
                    }
                    // What the person never asked for in so many words doesn't complain either.
                    if (announce || action != ThreadAction.MarkRead) _messages.trySend(
                        InboxMessage(
                            text = "Couldn't ${verb(action)} “${row.displayTitle.take(40)}”, so it was put back: " +
                                (e.message ?: "network error"),
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    fun undo(spec: UndoSpec, row: InboxRow) = perform(row, spec.action, announce = false, restore = spec.restore)

    private data class Req(val action: InboxAction, val until: Long? = null)

    private fun isReflected(response: InboxListResponse, threadId: String, patch: RowPatch): Boolean {
        val row = response.rows.firstOrNull { it.threadId == threadId }
        return when {
            patch.deleted -> row == null
            row == null -> patch.state == InboxState.SETTLED
            patch.state != null -> row.state == patch.state
            else -> true
        }
    }

    private fun successMessage(row: InboxRow, action: ThreadAction): InboxMessage? {
        val title = row.displayTitle.take(40)
        return when (action) {
            // A settle keeps the pin on the server, so unsettle alone brings a pinned thread back pinned.
            ThreadAction.Settle -> InboxMessage(
                "Settled “$title”",
                UndoSpec(row.threadId, ThreadAction.Unsettle, row.state.takeIf { it == InboxState.PINNED }),
            )
            is ThreadAction.Snooze -> InboxMessage(
                "Snoozed · ${action.option.label.lowercase()}",
                UndoSpec(row.threadId, ThreadAction.Wake),
            )
            ThreadAction.Pin -> InboxMessage("Pinned", UndoSpec(row.threadId, ThreadAction.Unpin))
            ThreadAction.Unpin -> InboxMessage("Unpinned", UndoSpec(row.threadId, ThreadAction.Pin))
            ThreadAction.Delete -> InboxMessage("Deleted “$title”")
            ThreadAction.Unsettle -> InboxMessage("Moved back to Inbox")
            ThreadAction.Wake -> InboxMessage("Woke “$title”")
            ThreadAction.MarkRead -> null
        }
    }

    private fun verb(action: ThreadAction): String = when (action) {
        ThreadAction.Pin -> "pin"
        ThreadAction.Unpin -> "unpin"
        is ThreadAction.Snooze -> "snooze"
        ThreadAction.Wake -> "wake"
        ThreadAction.Settle -> "settle"
        ThreadAction.Unsettle -> "unsettle"
        ThreadAction.MarkRead -> "mark read"
        ThreadAction.Delete -> "delete"
    }
}
