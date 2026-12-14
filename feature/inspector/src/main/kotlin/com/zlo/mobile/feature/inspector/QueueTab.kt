package com.zlo.mobile.feature.inspector

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.HoldReason
import com.zlo.mobile.core.model.QueueDoc
import com.zlo.mobile.core.model.QueueItem
import com.zlo.mobile.core.model.QueueItemKind
import com.zlo.mobile.core.model.ZloRepository
import com.zlo.mobile.core.ui.components.ZloPrimaryButton
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val QUEUE_POLL_MS = 4_000L

internal class QueueState(
    private val repository: ZloRepository,
    private val threadId: String,
    private val scope: CoroutineScope,
    private val notify: (String) -> Unit,
) {
    var queue by mutableStateOf<QueueDoc?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var mutating by mutableStateOf(false)
        private set

    fun load() {
        if (loading) return
        loading = true
        scope.launch {
            repository.getThreadQueue(threadId)
                .onSuccess { queue = it; error = null }
                .onFailure { error = it.userMessage() }
            loading = false
        }
    }

    private var revision = 0L

    suspend fun poll() {
        if (mutating) return
        val before = revision
        repository.getThreadQueue(threadId).onSuccess { if (before == revision) queue = it }
    }

    fun move(itemId: String, up: Boolean) {
        val ordered = queue?.items?.sortedBy { it.position } ?: return
        val index = ordered.indexOfFirst { it.id == itemId }
        if (index < 0 || ordered[index].isSending) return
        val neighbor = if (up) index - 1 else index + 1
        if (ordered.getOrNull(neighbor)?.isSending != false) return
        // To move down one place, insert before the item after the neighbor (null means end).
        val before = ordered.getOrNull(if (up) neighbor else neighbor + 1)
        mutate("reorder", itemId, beforeId = before?.id)
    }

    fun mutate(action: String, itemId: String? = null, text: String? = null, beforeId: String? = null, success: String? = null) {
        if (mutating) return
        revision++
        mutating = true
        scope.launch {
            repository.mutateQueue(threadId, action, itemId = itemId, text = text, beforeId = beforeId)
                .onSuccess {
                    queue = it
                    success?.let(notify)
                }
                .onFailure { notify(it.userMessage()) }
            mutating = false
        }
    }
}

@Composable
internal fun QueueTab(state: QueueState, modifier: Modifier = Modifier) {
    LaunchedEffect(Unit) { if (state.queue == null) state.load() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(QUEUE_POLL_MS)
            state.poll()
        }
    }

    var editing by remember { mutableStateOf<QueueItem?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val queue = state.queue

    Column(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.error?.let { msg -> item(key = "error") { InlineError(msg, onRetry = state::load) } }

            if (queue == null) {
                if (state.loading) {
                    item(key = "loading") { LoadingRows() }
                }
                return@LazyColumn
            }

            item(key = "header") {
                QueueHeader(
                    queue = queue,
                    enabled = !state.mutating,
                    onHold = { state.mutate("hold", success = "Queue held") },
                    onRelease = { state.mutate("release", success = "Queue resumed") },
                )
            }

            if (queue.items.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = "No messages waiting. Add a follow-up below.",
                        modifier = Modifier.padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ZloTheme.colors.textSecondary,
                    )
                }
            }

            val ordered = queue.items.sortedBy { it.position }
            itemsIndexed(ordered, key = { _, it -> it.id }) { index, item ->
                QueueItemRow(
                    item = item,
                    index = index,
                    onUp = if (ordered.getOrNull(index - 1)?.isSending == false) {
                        { state.move(item.id, up = true) }
                    } else null,
                    onDown = if (ordered.getOrNull(index + 1)?.isSending == false) {
                        { state.move(item.id, up = false) }
                    } else null,
                    enabled = !state.mutating && !item.isSending,
                    onSendNow = { state.mutate("send_now", itemId = item.id, success = "Sending now") },
                    onEdit = { editing = item },
                    onRemove = { state.mutate("remove", itemId = item.id, success = "Removed from queue") },
                )
            }
            if (ordered.isNotEmpty()) item(key = "clear") {
                ZloTextButton("Clear queue", { confirmClear = true }, enabled = !state.mutating)
            }
        }

        if (queue != null) {
            HorizontalDivider(color = ZloTheme.colors.hairline)
            QuickAddBar(
                enabled = !state.mutating,
                onAdd = { text -> state.mutate("add", text = text, success = "Queued") },
            )
        }
    }

    editing?.let { item ->
        EditQueueItemDialog(
            initial = item.text,
            onDismiss = { editing = null },
            onSave = { text ->
                editing = null
                state.mutate("edit", itemId = item.id, text = text, success = "Updated")
            },
        )
    }
    if (confirmClear) {
        ConfirmDialog(
            title = "Clear queue?",
            message = "Removes every queued message for this thread.",
            confirmLabel = "Clear all",
            onConfirm = { state.mutate("clear", success = "Queue cleared") },
            onDismiss = { confirmClear = false },
        )
    }
}

private fun HoldReason?.describe(): String = when (this) {
    HoldReason.STOPPED -> "The run was stopped, so queued messages are paused."
    HoldReason.CANCELLED -> "The run was cancelled, so queued messages are paused."
    HoldReason.INTERRUPTED -> "The run was interrupted, so queued messages are paused."
    HoldReason.USER -> "You paused this queue."
    HoldReason.UNKNOWN, null -> "Queued messages will not be sent until you resume."
}

@Composable
private fun QueueHeader(
    queue: QueueDoc,
    enabled: Boolean,
    onHold: () -> Unit,
    onRelease: () -> Unit,
) {
    val colors = ZloTheme.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val label = when {
                queue.held -> "Queue paused"
                queue.compacting -> "Summarizing thread…"
                queue.running -> "After this run"
                else -> "Ready to send"
            }
            Text(label, style = MaterialTheme.typography.titleMedium,
                color = if (queue.held) colors.statusNeedsInput else colors.textPrimary)
            if (queue.held) Text(queue.holdReason.describe(), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        if (queue.held) ZloPrimaryButton("Resume", onRelease, enabled = enabled)
        else ZloTextButton("Pause queue", onHold, enabled = enabled)
    }
}

@Composable
private fun QueueItemRow(
    item: QueueItem,
    index: Int,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
    enabled: Boolean,
    onSendNow: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = ZloTheme.colors
    HorizontalDivider(color = colors.hairline)
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        val label = when {
            item.isSending -> "Sending…"
            item.kind == QueueItemKind.RECOVERED_STEER -> "Recovered message"
            item.kind == QueueItemKind.DEFERRED_STEER -> "Deferred message"
            index == 0 -> "Next"
            else -> "Message ${index + 1}"
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
        Text(item.text.ifBlank { "(empty message)" }, Modifier.padding(vertical = 6.dp),
            style = MaterialTheme.typography.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis)
        if (!item.isSending) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (onUp != null || onDown != null) {
                IconButton(onClick = { onUp?.invoke() }, enabled = enabled && onUp != null) {
                    Icon(Icons.Filled.KeyboardArrowUp, "Move message ${index + 1} up")
                }
                IconButton(onClick = { onDown?.invoke() }, enabled = enabled && onDown != null) {
                    Icon(Icons.Filled.KeyboardArrowDown, "Move message ${index + 1} down")
                }
            }
            Spacer(Modifier.weight(1f))
            ZloTextButton("Send now", onSendNow, enabled = enabled)
            IconButton(onClick = onEdit, enabled = enabled) { Icon(Icons.Filled.Edit, "Edit message ${index + 1}", Modifier.size(18.dp)) }
            IconButton(onClick = onRemove, enabled = enabled) { Icon(Icons.Filled.DeleteOutline, "Remove message ${index + 1}", Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun QuickAddBar(enabled: Boolean, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text("Queue a follow-up…") },
            maxLines = 4,
            shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.size(8.dp))
        FilledIconButton(
            onClick = {
                val trimmed = text.trim()
                if (trimmed.isNotEmpty()) {
                    onAdd(trimmed)
                    text = ""
                }
            },
            enabled = enabled && text.isNotBlank(),
        ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Add to queue")
        }
    }
}

@Composable
private fun EditQueueItemDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit queued message") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 10,
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.trim()) }, enabled = text.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
