package com.zlo.mobile.feature.inspector

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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

    suspend fun poll() {
        if (mutating) return
        repository.getThreadQueue(threadId).onSuccess { queue = it }
    }

    fun mutate(action: String, itemId: String? = null, text: String? = null, success: String? = null) {
        mutating = true
        scope.launch {
            repository.mutateQueue(threadId, action, itemId = itemId, text = text)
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
                    item(key = "loading") {
                        Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        }
                    }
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

            item(key = "items-label") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel(
                        if (queue.items.isEmpty()) "Queued messages" else "Queued messages · ${queue.items.size}",
                        Modifier.weight(1f),
                    )
                    if (queue.items.isNotEmpty()) {
                        TextButton(onClick = { confirmClear = true }, enabled = !state.mutating) {
                            Text("Clear all", color = ZloTheme.colors.statusFailed)
                        }
                    }
                }
            }

            if (queue.items.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = "Nothing queued. Messages you queue while a run is active appear here.",
                        modifier = Modifier.padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ZloTheme.colors.textSecondary,
                    )
                }
            }

            val ordered = queue.items.sortedBy { it.position }
            itemsIndexed(ordered, key = { _, it -> it.id }) { index, item ->
                QueueItemCard(
                    item = item,
                    isNext = index == 0,
                    enabled = !state.mutating && !item.isSending,
                    onSendNow = { state.mutate("send_now", itemId = item.id, success = "Sending now") },
                    onEdit = { editing = item },
                    onRemove = { state.mutate("remove", itemId = item.id, success = "Removed from queue") },
                )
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
    Column(Modifier.padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                queue.compacting -> InspectorPill("Compacting", colors.statusLimited, colors.statusLimitedBg)
                queue.running -> InspectorPill("Running", colors.statusWorking, colors.statusWorkingBg)
                else -> InspectorPill("Idle", colors.textSecondary, colors.surfaceElevated)
            }
            val meta = listOfNotNull(queue.runtime, queue.delivery?.let { "delivery: $it" }).joinToString(" · ")
            Text(
                meta,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!queue.held) {
                OutlinedButton(onClick = onHold, enabled = enabled) {
                    Icon(Icons.Filled.Pause, null, Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Hold queue")
                }
            }
        }
        if (queue.held) {
            Spacer(Modifier.height(10.dp))
            val shape = RoundedCornerShape(14.dp)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, colors.statusNeedsInput.copy(alpha = 0.45f), shape),
                shape = shape,
                color = colors.statusNeedsInputBg,
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("Queue held", style = MaterialTheme.typography.titleMedium, color = colors.statusNeedsInput)
                    Spacer(Modifier.height(2.dp))
                    Text(queue.holdReason.describe(), style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onRelease,
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.statusNeedsInput),
                    ) {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Resume queue")
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueItemCard(
    item: QueueItem,
    isNext: Boolean,
    enabled: Boolean,
    onSendNow: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = ZloTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val (kindLabel, fg, bg) = when (item.kind) {
        QueueItemKind.MESSAGE -> Triple("Message", colors.statusWorking, colors.statusWorkingBg)
        QueueItemKind.DEFERRED_STEER -> Triple("Steer", colors.statusLimited, colors.statusLimitedBg)
        QueueItemKind.RECOVERED_STEER -> Triple("Recovered steer", colors.statusNeedsInput, colors.statusNeedsInputBg)
        QueueItemKind.OTHER -> Triple("Queued", colors.textSecondary, colors.surfaceElevated)
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, colors.hairline, shape),
        shape = shape,
        color = colors.surfaceCard,
    ) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InspectorPill(kindLabel, fg, bg, dot = false)
                if (item.isSending) {
                    InspectorPill("Sending…", colors.statusWorking, colors.statusWorkingBg)
                } else if (isNext) {
                    Text("Next up", style = MaterialTheme.typography.labelMedium, color = colors.textTertiary)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.text.ifBlank { "(empty message)" },
                modifier = Modifier.padding(end = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                TextButton(onClick = onSendNow, enabled = enabled) {
                    Icon(Icons.Filled.VerticalAlignTop, null, Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Send now")
                }
                TextButton(onClick = onEdit, enabled = enabled) {
                    Icon(Icons.Filled.Edit, null, Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Edit")
                }
                TextButton(onClick = onRemove, enabled = enabled) {
                    Icon(Icons.Filled.Delete, null, Modifier.size(16.dp), tint = colors.statusFailed)
                    Spacer(Modifier.size(4.dp))
                    Text("Remove", color = colors.statusFailed)
                }
            }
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
