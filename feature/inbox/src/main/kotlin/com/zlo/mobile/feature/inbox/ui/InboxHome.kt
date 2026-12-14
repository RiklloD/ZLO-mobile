package com.zlo.mobile.feature.inbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.InboxSections
import com.zlo.mobile.feature.inbox.domain.InboxThreadNode
import com.zlo.mobile.feature.inbox.state.InboxHomeViewModel
import com.zlo.mobile.feature.inbox.state.ThreadAction

internal const val PAGE_SIZE = 50

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InboxHome(
    container: AppContainer,
    onOpenThread: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenHostSwitcher: () -> Unit,
    onOpenMonitorSettings: () -> Unit,
    onNewThread: (String?) -> Unit,
) {
    val vm: InboxHomeViewModel = viewModel { InboxHomeViewModel(container) }
    val sections by vm.sections.collectAsStateWithLifecycle()
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val expanded by vm.expanded.collectAsStateWithLifecycle()
    val reasons by vm.reasons.previews.collectAsStateWithLifecycle()
    val cachedLoaded by vm.cachedInboxLoaded.collectAsStateWithLifecycle()
    val profileFilter by vm.profileFilter.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    val actionsUi = rememberThreadActionsUiState()
    val listState = rememberLazyListState()
    val owner = LocalLifecycleOwner.current

    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.runLiveSync() }
    }
    LaunchedEffect(sections) { sections?.let(vm::requestReasons) }
    InboxMessagesEffect(vm.actions.messages, snackbar, vm::undo)

    val now = rememberTicker(sections?.hasRunning == true)
    val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }

    val openThread: (String) -> Unit = { id ->
        vm.rowById(id)?.takeIf(InboxOrganizer::isUnread)?.let {
            vm.actions.perform(it, ThreadAction.MarkRead, announce = false)
        }
        onOpenThread(id)
    }
    val longPress: (InboxRow) -> Unit = { actionsUi.sheetRow = it }
    val settle: (InboxRow) -> Unit = { vm.perform(it, ThreadAction.Settle) }

    Scaffold(
        containerColor = ZloTheme.colors.surfaceCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text("New") },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                expanded = fabExpanded,
                onClick = { onNewThread(profileFilter) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            InboxTopBar(
                container = container,
                onOpenHostSwitcher = onOpenHostSwitcher,
                onOpenSearch = onOpenSearch,
                onOpenMonitorSettings = onOpenMonitorSettings,
            )
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { vm.refresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
                val s = sections
                if (s == null || (!cachedLoaded && s.isEmpty)) {
                    SkeletonList()
                } else {
                    InboxList(
                        sections = s,
                        listState = listState,
                        expanded = expanded,
                        reasons = reasons,
                        now = now,
                        onToggleExpanded = vm::toggleExpanded,
                        onOpen = openThread,
                        onLongPress = longPress,
                        onSettle = settle,
                        onProfileFilter = vm::setProfileFilter,
                        onOpenSearch = onOpenSearch,
                        onNewThread = { onNewThread(profileFilter) },
                    )
                }
            }
        }
    }

    ThreadActionsHost(actionsUi) { row, action -> vm.perform(row, action) }
}

@Composable
internal fun InboxTopBar(
    container: AppContainer,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMonitorSettings: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HostPill(container, onOpenHostSwitcher)
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onOpenSearch) {
            Icon(Icons.Rounded.Search, contentDescription = "Search & archive", tint = ZloTheme.colors.textSecondary)
        }
        if (onOpenMonitorSettings != null) {
            IconButton(onClick = onOpenMonitorSettings) {
                Icon(
                    Icons.Outlined.MonitorHeart,
                    contentDescription = "Monitor & settings",
                    tint = ZloTheme.colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun InboxList(
    sections: InboxSections,
    listState: LazyListState,
    expanded: Set<String>,
    reasons: Map<String, String>,
    now: () -> Long,
    onToggleExpanded: (String) -> Unit,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
    onSettle: (InboxRow) -> Unit,
    onProfileFilter: (String?) -> Unit,
    onOpenSearch: () -> Unit,
    onNewThread: () -> Unit,
) {
    val c = ZloTheme.colors
    var readyLimit by rememberSaveable(sections.profileFilter) { mutableIntStateOf(PAGE_SIZE) }
    val names = sections.profileNames

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 112.dp),
    ) {
        item(key = "summary", contentType = "summary") {
            SummaryStrip(sections)
        }

        if (sections.isEmpty) {
            item(key = "empty", contentType = "empty") {
                Box(Modifier.fillParentMaxSize(0.8f)) {
                    ZloEmptyState(
                        title = "All clear",
                        subtitle = if (sections.snoozedCount > 0) {
                            "Nothing needs you right now. ${sections.snoozedCount} snoozed thread${if (sections.snoozedCount == 1) "" else "s"} will be back later."
                        } else {
                            "Nothing needs you right now. Start a thread and it'll show up here."
                        },
                        actionLabel = "New thread",
                        onAction = onNewThread,
                    )
                }
            }
            return@LazyColumn
        }

        if (sections.needsYou.isNotEmpty()) {
            item(key = "h:needs", contentType = "header") {
                SectionHeader("Needs you", sections.needsYou.size, accent = c.statusNeedsInput)
            }
            items(sections.needsYou, key = { it.key }, contentType = { "needs" }) { item ->
                val row = item.row
                SwipeToSettle(
                    enabled = row != null,
                    onSettle = { row?.let(onSettle) },
                    modifier = Modifier
                        .animateItem()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    NeedsYouCard(
                        item = item,
                        reason = row?.let { reasons[it.threadId] },
                        profileName = row?.let { names[it.profileId] ?: it.profileId },
                        onOpen = onOpen,
                        onLongPress = onLongPress,
                    )
                }
            }
        }

        if (sections.pinned.isNotEmpty()) {
            item(key = "h:pinned", contentType = "header") {
                SectionHeader("Pinned", sections.pinned.size, accent = c.statusPinned)
            }
            item(key = "pinned-rail", contentType = "rail") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(sections.pinned, key = { it.threadId }) { node ->
                        PinnedRailCard(
                            node = node,
                            profileName = names[node.row.profileId],
                            onOpen = onOpen,
                            onLongPress = onLongPress,
                        )
                    }
                }
            }
        }

        if (sections.running.isNotEmpty()) {
            item(key = "h:running", contentType = "header") {
                SectionHeader("Running now", sections.running.size, accent = c.statusWorking)
            }
            threadCards(
                keyPrefix = "run",
                nodes = sections.running,
                names = names,
                expanded = expanded,
                now = now,
                onToggleExpanded = onToggleExpanded,
                onOpen = onOpen,
                onLongPress = onLongPress,
                onSettle = onSettle,
            )
        }

        val filterActive = sections.profileFilter != null
        if (sections.ready.isNotEmpty() || filterActive) {
            item(key = "h:ready", contentType = "header") {
                SectionHeader("Ready & active", sections.ready.size)
            }
            if (sections.profileChips.size > 1 || filterActive) {
                item(key = "profile-filter", contentType = "filter") {
                    Box(Modifier.padding(bottom = 6.dp)) {
                        ProfileFilterBar(
                            chips = sections.profileChips,
                            selected = sections.profileFilter,
                            onSelect = onProfileFilter,
                        )
                    }
                }
            }
            if (sections.ready.isEmpty()) {
                item(key = "ready-empty", contentType = "note") {
                    Text(
                        text = "Nothing ready in ${names[sections.profileFilter] ?: "this profile"}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textTertiary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
            val visibleReady = if (sections.ready.size > readyLimit) sections.ready.subList(0, readyLimit) else sections.ready
            threadCards(
                keyPrefix = "ready",
                nodes = visibleReady,
                names = names,
                expanded = expanded,
                now = now,
                onToggleExpanded = onToggleExpanded,
                onOpen = onOpen,
                onLongPress = onLongPress,
                onSettle = onSettle,
                showProfile = !filterActive,
            )
            val remaining = sections.ready.size - visibleReady.size
            if (remaining > 0) {
                item(key = "show-more", contentType = "more") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = { readyLimit += PAGE_SIZE }) {
                            Text("Show ${minOf(PAGE_SIZE, remaining)} more · $remaining hidden")
                        }
                    }
                }
            }
        }

        if (sections.snoozedCount > 0) {
            item(key = "snoozed-footer", contentType = "footer") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenSearch)
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "${sections.snoozedCount} snoozed · Search & archive →",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.textTertiary,
                    )
                }
            }
        }
    }
}

internal fun LazyListScope.threadCards(
    keyPrefix: String,
    nodes: List<InboxThreadNode>,
    names: Map<String, String>,
    expanded: Set<String>,
    now: () -> Long,
    onToggleExpanded: (String) -> Unit,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
    onSettle: (InboxRow) -> Unit,
    showProfile: Boolean = true,
    swipeEnabled: Boolean = true,
) {
    items(nodes, key = { "$keyPrefix:${it.threadId}" }, contentType = { keyPrefix }) { node ->
        SwipeToSettle(
            enabled = swipeEnabled,
            onSettle = { onSettle(node.row) },
            modifier = Modifier
                .animateItem()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            ThreadCard(
                node = node,
                profileName = names[node.row.profileId] ?: node.row.profileId,
                now = now,
                expanded = node.threadId in expanded,
                onToggleExpanded = { onToggleExpanded(node.threadId) },
                onOpen = onOpen,
                onLongPress = onLongPress,
                showProfile = showProfile,
            )
        }
    }
}

@Composable
private fun SummaryStrip(sections: InboxSections) {
    val c = ZloTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "Inbox",
            style = MaterialTheme.typography.headlineSmall,
            color = c.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Stat(sections.needsYou.size, "need you", c.statusNeedsInput)
        Stat(sections.liveCount, "running", c.statusWorking)
    }
}

@Composable
private fun Stat(value: Int, label: String, color: Color) {
    val c = ZloTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (value > 0) color else c.textTertiary.copy(alpha = 0.5f)),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            "$value $label",
            style = MaterialTheme.typography.labelLarge,
            color = if (value > 0) c.textSecondary else c.textTertiary,
        )
    }
}
