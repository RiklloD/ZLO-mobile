package com.zlo.mobile.feature.inbox.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.zlo.mobile.core.ui.components.ZloPrimaryButton
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.InboxSections
import com.zlo.mobile.feature.inbox.domain.InboxThreadNode
import com.zlo.mobile.feature.inbox.state.InboxHomeViewModel
import com.zlo.mobile.feature.inbox.state.ReasonPreviewLoader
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
    val failed by vm.refreshError.collectAsStateWithLifecycle()
    val cachedLoaded by vm.cachedInboxLoaded.collectAsStateWithLifecycle()
    val profileFilter by vm.profileFilter.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    val actionsUi = rememberThreadActionsUiState()
    val listState = rememberLazyListState()
    val owner = LocalLifecycleOwner.current

    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.runLiveSync() }
    }
    InboxMessagesEffect(vm.actions.messages, snackbar, vm::undo)

    val now = rememberTicker(sections?.hasRunning == true)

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
        bottomBar = {
            if (sections?.isEmpty != true || profileFilter != null) {
                Column {
                    HorizontalDivider(thickness = ZloTheme.hairline, color = ZloTheme.colors.hairline)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (sections?.isEmpty == false) "Swipe left to settle" else "", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall, color = ZloTheme.colors.textSecondary)
                        ZloPrimaryButton("New thread", { onNewThread(profileFilter) })
                    }
                }
            }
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
            if (failed) RefreshError { vm.refresh() }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { vm.refresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
                val s = sections
                if (s == null || (!cachedLoaded && s.isEmpty && !failed)) {
                    SkeletonList()
                } else {
                    InboxList(
                        sections = s,
                        listState = listState,
                        expanded = expanded,
                        reasons = vm.reasons,
                        failed = failed,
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
        Box(Modifier.weight(1f)) { HostPill(container, onOpenHostSwitcher) }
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
    reasons: ReasonPreviewLoader,
    failed: Boolean,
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
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        item(key = "title") {
            ScreenHeading("Inbox")
        }

        if (sections.isEmpty && sections.profileFilter == null) {
            item(key = "empty", contentType = "empty") {
                Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(.85f)) {
                    ZloEmptyState(
                        title = if (failed) "Inbox unavailable" else "All clear",
                        subtitle = if (failed) "Check your connection and pull down to refresh." else if (sections.snoozedCount > 0) {
                            "Nothing needs you right now. ${sections.snoozedCount} snoozed thread${if (sections.snoozedCount == 1) "" else "s"} will be back later."
                        } else {
                            "Nothing needs you right now. Start a thread and it'll show up here."
                        },
                        actionLabel = if (sections.snoozedCount > 0) "Search & archive" else "New thread",
                        onAction = if (sections.snoozedCount > 0) onOpenSearch else onNewThread,
                    )
                }
            }
            return@LazyColumn
        }

        if (sections.needsYou.isNotEmpty()) {
            item(key = "h:needs", contentType = "header") {
                SectionHeader("Needs you")
            }
            items(sections.needsYou, key = { it.key }, contentType = { "needs" }) { item ->
                val node = item.node
                if (node == null) {
                    ThreadRow(null, item.requests.firstOrNull()?.title ?: "Agent request", null, now,
                        item.threadId?.let { { onOpen(it) } }, null, attention = item)
                } else {
                    SwipeToSettle(true, { onSettle(node.row) }, Modifier.animateItem(placementSpec = tween(180))) {
                        ThreadCard(node, names[node.row.profileId] ?: node.row.profileId, now,
                            node.threadId in expanded, { onToggleExpanded(node.threadId) }, onOpen, onLongPress,
                            if (item.requests.isEmpty()) preview(node.row, reasons) else null, item)
                    }
                }
            }
        }

        fun group(key: String, title: String, nodes: List<InboxThreadNode>) {
            if (nodes.isEmpty()) return
            item(key = "h:$key", contentType = "header") { SectionHeader(title) }
            threadCards(key, nodes, names, expanded, now, onToggleExpanded, onOpen, onLongPress, onSettle, reasons)
        }
        group("running", "Running", sections.running)
        val waiting = sections.needsYou.mapNotNull { it.threadId }.toSet()
        group("pinned", "Pinned", sections.pinned.filterNot { it.threadId in waiting })

        val filterActive = sections.profileFilter != null
        if (sections.ready.isNotEmpty() || filterActive) {
            item(key = "h:ready", contentType = "header") {
                SectionHeader("Recent") {
                    if (sections.profileChips.size > 1 || filterActive) {
                        ProfileFilter(sections.profileChips.map { it.profileId to it.displayName },
                            sections.profileFilter, onProfileFilter)
                    }
                }
            }
            if (sections.ready.isEmpty()) {
                item(key = "ready-empty", contentType = "note") {
                    Text(
                        text = "No recent threads in ${names[sections.profileFilter] ?: "this profile"}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textSecondary,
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
                reasons = reasons,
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
                        color = c.textSecondary,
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
    reasons: ReasonPreviewLoader,
    showProfile: Boolean = true,
    swipeEnabled: Boolean = true,
) {
    items(nodes, key = { "$keyPrefix:${it.threadId}" }, contentType = { keyPrefix }) { node ->
        SwipeToSettle(
            enabled = swipeEnabled,
            onSettle = { onSettle(node.row) },
            modifier = Modifier.animateItem(placementSpec = tween(180)),
        ) {
            ThreadCard(
                node = node,
                profileName = if (showProfile) names[node.row.profileId] ?: node.row.profileId else null,
                now = now,
                expanded = node.threadId in expanded,
                onToggleExpanded = { onToggleExpanded(node.threadId) },
                onOpen = onOpen,
                onLongPress = onLongPress,
                preview = preview(node.row, reasons),
                showPin = false,
            )
        }
    }
}

@Composable
private fun preview(row: InboxRow, loader: ReasonPreviewLoader): String? {
    val value by produceState<String?>(null, loader, row.threadId, row.lastActivityAt, row.status) {
        value = null
        value = loader.load(row)
    }
    return value
}

@Composable
internal fun ScreenHeading(title: String) {
    Text(title, Modifier.padding(start = 20.dp, top = 6.dp, bottom = 2.dp),
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
        color = ZloTheme.colors.textPrimary)
}

@Composable
internal fun DraftButton(expanded: Boolean, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        text = { Text("New thread") },
        icon = { Icon(Icons.Rounded.Add, contentDescription = if (expanded) null else "New thread") },
        expanded = expanded,
        onClick = onClick,
        containerColor = ZloTheme.colors.textPrimary,
        contentColor = ZloTheme.colors.surfaceCanvas,
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
    )
}

@Composable
internal fun RefreshError(retry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Couldn’t refresh. Check your connection.", Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium, color = ZloTheme.colors.statusFailed)
        TextButton(onClick = retry) { Text("Retry") }
    }
}
