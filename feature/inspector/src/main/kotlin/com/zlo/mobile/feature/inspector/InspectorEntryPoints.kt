package com.zlo.mobile.feature.inspector

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.launch

private enum class InspectorTab(val title: String) { Subagents("Subagents"), Queue("Queue"), Git("Git") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadInspectorSheet(
    container: AppContainer,
    threadId: String,
    onDismiss: () -> Unit,
    onOpenThread: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val notify: (String) -> Unit = remember(snackbar, scope) {
        { msg -> scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } }
    }
    val repository = container.repository
    val subagents = remember(threadId) { SubagentsState(repository, threadId, scope, notify) }
    val queue = remember(threadId) { QueueState(repository, threadId, scope, notify) }
    val git = remember(threadId) { GitState(repository, threadId, scope, notify) }
    var tabIndex by rememberSaveable(threadId) { mutableIntStateOf(0) }
    LaunchedEffect(threadId) {
        // Subagents and queue are cheap; load both up front so tab badges show counts immediately.
        subagents.load()
        queue.load()
    }

    val close: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ZloTheme.colors.surfaceCanvas,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Inspector", style = MaterialTheme.typography.titleLarge, color = ZloTheme.colors.textPrimary)
                        Text(
                            text = threadId,
                            style = MaterialTheme.typography.labelSmall,
                            color = ZloTheme.colors.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = close) { Icon(Icons.Filled.Close, contentDescription = "Close inspector") }
                }

                val tabs = InspectorTab.entries
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    tabs.forEachIndexed { index, tab ->
                        SegmentedButton(
                            selected = tabIndex == index,
                            onClick = { tabIndex = index },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                            icon = {},
                        ) {
                            Text(tabLabel(tab, subagents, queue, git), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                val openThread: (String) -> Unit = { id -> onOpenThread(id) }
                when (tabs[tabIndex]) {
                    InspectorTab.Subagents -> SubagentsTab(subagents, openThread, Modifier.weight(1f))
                    InspectorTab.Queue -> QueueTab(queue, Modifier.weight(1f))
                    InspectorTab.Git -> GitTab(git, Modifier.weight(1f))
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))
        }
    }
}

private fun tabLabel(tab: InspectorTab, subagents: SubagentsState, queue: QueueState, git: GitState): String {
    val count = when (tab) {
        InspectorTab.Subagents -> subagents.tasks.count { it.status.isLive }.takeIf { it > 0 }
            ?: subagents.tasks.size.takeIf { subagents.loaded && it > 0 }
        InspectorTab.Queue -> queue.queue?.items?.size?.takeIf { it > 0 }
        InspectorTab.Git -> git.status?.changes?.size?.takeIf { it > 0 }
    }
    return if (count != null) "${tab.title} · $count" else tab.title
}
