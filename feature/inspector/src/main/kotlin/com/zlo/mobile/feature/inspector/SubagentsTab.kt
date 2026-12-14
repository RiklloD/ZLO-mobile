package com.zlo.mobile.feature.inspector

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.SubdirectoryArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.LineageLink
import com.zlo.mobile.core.model.PeerLinkSummary
import com.zlo.mobile.core.model.TaskStatus
import com.zlo.mobile.core.model.TaskView
import com.zlo.mobile.core.model.ThreadLineageResponse
import com.zlo.mobile.core.model.ZloRepository
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TASK_POLL_MS = 3_000L

internal class SubagentsState(
    private val repository: ZloRepository,
    private val threadId: String,
    private val scope: CoroutineScope,
    private val notify: (String) -> Unit,
) {
    var tasks by mutableStateOf<List<TaskView>>(emptyList())
        private set
    var lineage by mutableStateOf<ThreadLineageResponse?>(null)
        private set
    var peers by mutableStateOf<List<PeerLinkSummary>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    val hasLiveTasks: Boolean get() = tasks.any { it.status.isLive }

    fun load() {
        if (loading) return
        loading = true
        scope.launch {
            val tasksD = async { repository.getThreadTasks(threadId) }
            val lineageD = async { repository.getThreadLineage(threadId) }
            val peersD = async { repository.listPeerLinks() }
            tasksD.await()
                .onSuccess { tasks = it.tasks; error = null }
                .onFailure { error = it.userMessage() }
            // Lineage and peers are optional extras; their failure should not block the tab.
            lineageD.await().onSuccess { lineage = it }
            peersD.await().onSuccess { peers = it }
            loading = false
            loaded = true
        }
    }

    suspend fun pollTasks() {
        repository.getThreadTasks(threadId).onSuccess { tasks = it.tasks }
    }

    fun cancel(task: TaskView) {
        scope.launch {
            repository.cancelTask(task.taskId, reason = "Cancelled from ZLO Mobile")
                .onSuccess {
                    tasks = tasks.map { if (it.taskId == task.taskId) it.copy(cancelRequested = true) else it }
                    notify("Cancel requested")
                    pollTasks()
                }
                .onFailure { notify(it.userMessage()) }
        }
    }

    fun fork(summary: Boolean, title: String?, onForked: (String) -> Unit) {
        busy = true
        scope.launch {
            repository.forkThread(threadId, summary = summary, title = title?.takeIf { it.isNotBlank() })
                .onSuccess { res ->
                    val newId = res.threadId
                    if (res.ok && !newId.isNullOrBlank()) {
                        onForked(newId)
                    } else {
                        notify(res.message ?: res.error ?: "Fork failed")
                    }
                }
                .onFailure { notify(it.userMessage()) }
            busy = false
        }
    }

    fun offload(peer: PeerLinkSummary, instruction: String?) {
        busy = true
        scope.launch {
            repository.offloadThread(threadId, peer.environmentId, instruction?.takeIf { it.isNotBlank() })
                .onSuccess { res ->
                    notify(
                        if (res.ok) {
                            "Offloaded to ${peer.label}" + (res.taskId?.let { " · task $it" } ?: "")
                        } else {
                            res.message ?: res.error ?: "Offload failed"
                        },
                    )
                    if (res.ok) pollTasks()
                }
                .onFailure { notify(it.userMessage()) }
            busy = false
        }
    }
}

@Composable
internal fun SubagentsTab(
    state: SubagentsState,
    onOpenThread: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { if (!state.loaded) state.load() }
    LaunchedEffect(state.hasLiveTasks) {
        while (state.hasLiveTasks) {
            delay(TASK_POLL_MS)
            state.pollTasks()
        }
    }

    var showFork by remember { mutableStateOf(false) }
    var showOffload by remember { mutableStateOf(false) }
    var confirmCancel by remember { mutableStateOf<TaskView?>(null) }
    val usablePeers = state.peers.filter { !it.revoked }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "actions") {
            QuickActionsRow(
                busy = state.busy,
                canOffload = usablePeers.isNotEmpty(),
                onFork = { showFork = true },
                onOffload = { showOffload = true },
            )
        }

        state.lineage?.let { lineage ->
            if (lineage.hasLinks()) {
                item(key = "lineage") { LineageSection(lineage, onOpenThread) }
            }
        }

        item(key = "tasks-label") {
            SectionLabel(if (state.tasks.isEmpty()) "Subagents" else "Subagents · ${state.tasks.size}")
        }

        state.error?.let { msg ->
            item(key = "error") { InlineError(msg, onRetry = state::load) }
        }

        when {
            state.loading && !state.loaded -> item(key = "loading") { LoadingRow() }
            state.tasks.isEmpty() && state.loaded && state.error == null -> item(key = "empty") {
                Text(
                    text = "No delegated subagents on this thread yet.",
                    modifier = Modifier.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ZloTheme.colors.textSecondary,
                )
            }
        }

        val sorted = state.tasks.sortedWith(
            compareByDescending<TaskView> { it.status.isLive }.thenByDescending { it.createdAt },
        )
        items(sorted, key = { it.taskId }) { task ->
            TaskCard(
                task = task,
                onOpenThread = onOpenThread,
                onCancel = { confirmCancel = task },
            )
        }
    }

    if (showFork) {
        ForkDialog(
            onDismiss = { showFork = false },
            onFork = { summary, title ->
                showFork = false
                state.fork(summary, title, onOpenThread)
            },
        )
    }
    if (showOffload) {
        OffloadDialog(
            peers = usablePeers,
            onDismiss = { showOffload = false },
            onOffload = { peer, instruction ->
                showOffload = false
                state.offload(peer, instruction)
            },
        )
    }
    confirmCancel?.let { task ->
        ConfirmDialog(
            title = "Cancel subagent?",
            message = "Stops \"${task.title.ifBlank { "this task" }}\" on ${task.engineLabel}. Work done so far stays in its thread.",
            confirmLabel = "Cancel task",
            onConfirm = { state.cancel(task) },
            onDismiss = { confirmCancel = null },
        )
    }
}

private fun ThreadLineageResponse.hasLinks() =
    delegatedFrom != null || forkedFrom != null || forks.isNotEmpty() || mergesIn.isNotEmpty() || mergesOut.isNotEmpty()

@Composable
private fun LoadingRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun QuickActionsRow(
    busy: Boolean,
    canOffload: Boolean,
    onFork: () -> Unit,
    onOffload: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onFork, enabled = !busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Fork thread")
            }
            if (canOffload) {
                OutlinedButton(onClick = onOffload, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Offload", maxLines = 1)
                }
            }
        }
        if (busy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineageSection(lineage: ThreadLineageResponse, onOpenThread: (String) -> Unit) {
    Column {
        SectionLabel("Lineage")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            lineage.delegatedFrom?.let { LineageChip("Delegated from", it, onOpenThread) }
            lineage.forkedFrom?.let { LineageChip("Forked from", it, onOpenThread) }
            lineage.forks.forEach { LineageChip("Fork", it, onOpenThread) }
            lineage.mergesIn.forEach { LineageChip("Merged in", it, onOpenThread) }
            lineage.mergesOut.forEach { LineageChip("Merged into", it, onOpenThread) }
        }
    }
}

@Composable
private fun LineageChip(prefix: String, link: LineageLink, onOpenThread: (String) -> Unit) {
    val label = link.title?.takeIf { it.isNotBlank() } ?: link.threadId.take(8)
    AssistChip(
        onClick = { if (link.threadId.isNotBlank()) onOpenThread(link.threadId) },
        label = {
            Text(
                "$prefix · $label",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            Icon(Icons.Filled.SubdirectoryArrowRight, contentDescription = null, modifier = Modifier.size(16.dp))
        },
        colors = AssistChipDefaults.assistChipColors(labelColor = ZloTheme.colors.textPrimary),
    )
}

@Composable
private fun taskStatusColors(status: TaskStatus): Pair<Color, Color> {
    val c = ZloTheme.colors
    return when (status) {
        TaskStatus.STARTING, TaskStatus.RUNNING, TaskStatus.WAITING_CHILDREN -> c.statusWorking to c.statusWorkingBg
        TaskStatus.WAITING -> c.statusLimited to c.statusLimitedBg
        TaskStatus.COMPLETED -> c.statusDone to c.statusDoneBg
        TaskStatus.FAILED, TaskStatus.INTERRUPTED -> c.statusFailed to c.statusFailedBg
        TaskStatus.CANCELLED, TaskStatus.UNKNOWN -> c.textSecondary to c.surfaceElevated
    }
}

@Composable
private fun TaskCard(
    task: TaskView,
    onOpenThread: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = ZloTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val (fg, bg) = taskStatusColors(task.status)
    val duration by taskDuration(task)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, colors.hairline, shape),
        shape = shape,
        color = colors.surfaceCard,
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InspectorPill(
                    label = if (task.cancelRequested && task.status.isLive) "Cancelling…" else task.status.label,
                    fg = fg,
                    bg = bg,
                )
                Text(
                    text = task.engineLabel,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                duration?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = task.title.ifBlank { task.role ?: "Subagent task" },
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            val progress = task.progress
            if (task.status.isLive && progress != null) {
                progress.lastTool?.takeIf { it.isNotBlank() }?.let { tool ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "▸ $tool" + if (progress.toolCount > 0) "  ·  ${progress.toolCount} tools" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.statusWorking,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                progress.latestOutput?.takeIf { it.isNotBlank() }?.let { out ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = out.trim(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(0.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.textSecondary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (progress.silentSeconds >= 60) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Quiet for ${formatSeconds(progress.silentSeconds)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textTertiary,
                    )
                }
            }
            if (task.pendingChildren > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${task.pendingChildren} nested subagent${if (task.pendingChildren == 1) "" else "s"} pending",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textTertiary,
                )
            }
            if (!task.status.isLive) {
                (task.error ?: task.summary)?.takeIf { it.isNotBlank() }?.let { text ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = text.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (task.error != null) colors.statusFailed else colors.textSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val childId = task.childThreadId
            val canCancel = task.status.isLive && !task.cancelRequested
            if (childId != null || canCancel) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (childId != null) {
                        OutlinedButton(onClick = { onOpenThread(childId) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Open thread")
                        }
                    }
                    if (canCancel) {
                        TextButton(onClick = onCancel) {
                            Icon(Icons.Filled.Close, null, Modifier.size(16.dp), tint = colors.statusFailed)
                            Spacer(Modifier.size(4.dp))
                            Text("Cancel", color = colors.statusFailed)
                        }
                    }
                }
            }
        }
    }
}

/** Live-ticking duration for running tasks, static for finished ones. */
@Composable
private fun taskDuration(task: TaskView) = produceState<String?>(null, task) {
    task.durationSeconds?.takeIf { !task.status.isLive }?.let {
        value = formatSeconds(it.toLong())
        return@produceState
    }
    val start = (task.startedAt ?: task.createdAt).takeIf { it > 0 }?.asEpochMillis() ?: return@produceState
    val end = task.finishedAt?.asEpochMillis()
    if (!task.status.isLive || end != null) {
        value = formatSeconds(((end ?: System.currentTimeMillis()) - start) / 1000)
        return@produceState
    }
    while (true) {
        value = formatSeconds((System.currentTimeMillis() - start) / 1000)
        delay(1_000)
    }
}

@Composable
private fun ForkDialog(onDismiss: () -> Unit, onFork: (summary: Boolean, title: String?) -> Unit) {
    var summary by remember { mutableStateOf(true) }
    var title by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Fork thread") },
        text = {
            Column {
                ChoiceRow(
                    selected = summary,
                    title = "Summary fork",
                    subtitle = "New thread seeded with a compact summary. Fast and cheap.",
                    onSelect = { summary = true },
                )
                ChoiceRow(
                    selected = !summary,
                    title = "Full fork",
                    subtitle = "New thread with the complete history copied over.",
                    onSelect = { summary = false },
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onFork(summary, title) }) { Text("Fork & open") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun OffloadDialog(
    peers: List<PeerLinkSummary>,
    onDismiss: () -> Unit,
    onOffload: (PeerLinkSummary, String?) -> Unit,
) {
    var selected by remember { mutableStateOf(peers.firstOrNull { it.access != "read_only" }) }
    var instruction by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Offload to linked machine") },
        text = {
            Column {
                Text(
                    "Continue this thread's work on another ZLO host you have linked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZloTheme.colors.textSecondary,
                )
                Spacer(Modifier.height(8.dp))
                peers.forEach { peer ->
                    val readOnly = peer.access == "read_only"
                    ChoiceRow(
                        selected = selected == peer,
                        title = peer.label,
                        subtitle = if (readOnly) "Read-only access — cannot run work" else "Access: ${peer.access}",
                        enabled = !readOnly,
                        onSelect = { selected = peer },
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text("Instruction (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected != null,
                onClick = { selected?.let { onOffload(it, instruction) } },
            ) { Text("Offload") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ChoiceRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    onSelect: () -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.size(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ZloTheme.colors.textSecondary)
        }
    }
}
