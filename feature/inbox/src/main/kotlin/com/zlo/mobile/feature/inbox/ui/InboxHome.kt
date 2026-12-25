package com.zlo.mobile.feature.inbox.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timelapse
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.formatRelativeTime
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.InboxShelves
import com.zlo.mobile.feature.inbox.domain.InboxThreadNode
import com.zlo.mobile.feature.inbox.domain.Shelf
import com.zlo.mobile.feature.inbox.domain.SnoozeTimes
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
    onBack: (() -> Unit)? = null,
) {
    val vm: InboxHomeViewModel = viewModel { InboxHomeViewModel(container) }
    val shelves by vm.shelves.collectAsStateWithLifecycle()
    val shelf by vm.shelf.collectAsStateWithLifecycle()
    val workingOpen by vm.workingOpen.collectAsStateWithLifecycle()
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val expanded by vm.expanded.collectAsStateWithLifecycle()
    val failed by vm.refreshError.collectAsStateWithLifecycle()
    val cachedLoaded by vm.cachedInboxLoaded.collectAsStateWithLifecycle()
    val profileFilter by vm.profileFilter.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    val actionsUi = rememberThreadActionsUiState()

    LiveInboxSync(vm)
    InboxMessagesEffect(vm.actions.messages, snackbar, vm::undo)

    val now = rememberTicker(shelves?.hasRunning == true)

    val openThread: (String) -> Unit = { id ->
        vm.rowById(id)?.takeIf(InboxOrganizer::isUnread)?.let {
            vm.actions.perform(it, ThreadAction.MarkRead, announce = false)
        }
        onOpenThread(id)
    }
    val longPress: (InboxRow) -> Unit = { actionsUi.sheetRow = it }

    Scaffold(
        containerColor = ZloTheme.colors.surfaceCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column {
                HorizontalDivider(thickness = ZloTheme.hairline, color = ZloTheme.colors.hairline)
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ShelfTabs(shelves, shelf, vm::setShelf, Modifier.weight(1f))
                    NewThreadButton { onNewThread(profileFilter) }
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
                onBack = onBack,
            )
            ShelfHeading(shelf, shelves, vm::setProfileFilter)
            if (failed) RefreshError { vm.refresh() }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { vm.refresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
                val s = shelves
                if (s == null || (!cachedLoaded && s.isInboxEmpty && s.working.isEmpty() && !failed)) {
                    SkeletonList()
                } else when (shelf) {
                    Shelf.INBOX -> InboxList(
                        shelves = s,
                        workingOpen = workingOpen,
                        expanded = expanded,
                        reasons = vm.reasons,
                        failed = failed,
                        now = now,
                        onToggleWorking = vm::toggleWorking,
                        onToggleExpanded = vm::toggleExpanded,
                        onOpen = openThread,
                        onLongPress = longPress,
                        onSettle = { vm.perform(it, ThreadAction.Settle) },
                        onNewThread = { onNewThread(profileFilter) },
                    )
                    Shelf.WORKING -> WorkingList(s, expanded, vm.reasons, now, vm::toggleExpanded, openThread, longPress)
                    Shelf.SNOOZED -> ParkedList(
                        nodes = s.snoozed,
                        names = s.profileNames,
                        snoozed = true,
                        onOpen = openThread,
                        onLongPress = longPress,
                        onBringBack = { vm.perform(it, ThreadAction.Wake) },
                    )
                    Shelf.SETTLED -> ParkedList(
                        nodes = s.settled,
                        names = s.profileNames,
                        snoozed = false,
                        onOpen = openThread,
                        onLongPress = longPress,
                        onBringBack = { vm.perform(it, ThreadAction.Unsettle) },
                    )
                }
            }
        }
    }

    ThreadActionsHost(actionsUi, container) { row, action -> vm.perform(row, action) }
}

/**
 * Inbox, Working, Snoozed, Settled: the same shelves the desktop sidebar deals threads
 * onto. It sits above the tab bar so a thumb reaches it; Inbox and Working carry their
 * count, the parked shelves only when something is there to come back.
 */
@Composable
private fun ShelfTabs(shelves: InboxShelves?, selected: Shelf, onSelect: (Shelf) -> Unit, modifier: Modifier = Modifier) {
    val c = ZloTheme.colors
    Row(modifier.selectableGroup()) {
        Shelf.entries.forEach { shelf ->
            val active = shelf == selected
            val count = shelves?.count(shelf) ?: 0
            Column(
                Modifier
                    .width(IntrinsicSize.Max)
                    .selectable(active, role = Role.Tab) { onSelect(shelf) },
            ) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(if (active) c.textPrimary else Color.Transparent))
                Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(shelf.label, maxLines = 1, style = MaterialTheme.typography.labelLarge,
                        color = if (active) c.textPrimary else c.textSecondary)
                    if (count > 0 && shelf != Shelf.SETTLED) {
                        Text("$count", maxLines = 1, style = MaterialTheme.typography.labelSmall,
                            color = if (shelf == Shelf.WORKING) c.statusWorking else c.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun NewThreadButton(onClick: () -> Unit) {
    val c = ZloTheme.colors
    Box(
        Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.textPrimary)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Add, contentDescription = "New thread", tint = c.surfaceCanvas)
    }
}

/** The shelf's name, how many threads it lists, and the profile filter that narrows every shelf. */
@Composable
private fun ShelfHeading(shelf: Shelf, shelves: InboxShelves?, onProfileFilter: (String?) -> Unit) {
    val c = ZloTheme.colors
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 6.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(shelf.label, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold, color = c.textPrimary)
        val count = shelves?.count(shelf) ?: 0
        if (count > 0) {
            Text("%,d".format(count), Modifier.padding(start = 10.dp, top = 4.dp),
                style = MaterialTheme.typography.titleMedium, color = c.textSecondary)
        }
        Box(Modifier.weight(1f))
        if (shelves != null && (shelves.profileChips.size > 1 || shelves.profileFilter != null)) {
            ProfileFilter(shelves.profileChips.map { it.profileId to it.displayName },
                shelves.profileFilter, onProfileFilter)
        }
    }
}

@Composable
internal fun InboxTopBar(
    container: AppContainer,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMonitorSettings: (() -> Unit)?,
    onOpenThreads: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = if (onBack == null) 14.dp else 4.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = ZloTheme.colors.textPrimary)
            }
        }
        Box(Modifier.weight(1f)) { HostPill(container, onOpenHostSwitcher) }
        if (onOpenThreads != null) {
            IconButton(onClick = onOpenThreads) {
                Icon(Icons.Outlined.Forum, contentDescription = "All conversations", tint = ZloTheme.colors.textSecondary)
            }
        }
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
    shelves: InboxShelves,
    workingOpen: Boolean,
    expanded: Set<String>,
    reasons: ReasonPreviewLoader,
    failed: Boolean,
    now: () -> Long,
    onToggleWorking: () -> Unit,
    onToggleExpanded: (String) -> Unit,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
    onSettle: (InboxRow) -> Unit,
    onNewThread: () -> Unit,
) {
    val names = shelves.profileNames
    val filterName = shelves.profileFilter?.let { names[it] ?: it }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (shelves.working.isNotEmpty()) {
            item(key = "h:working", contentType = "shelf") {
                WorkingShelfRow(shelves.working, workingOpen, now, onToggleWorking)
            }
            if (workingOpen) {
                threadCards("working", shelves.working, names, expanded, now, onToggleExpanded, onOpen,
                    onLongPress, onSettle, reasons, showProfile = filterName == null)
            }
        }

        if (shelves.isInboxEmpty) {
            item(key = "empty", contentType = "empty") {
                val parked = shelves.snoozed.size
                Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(if (shelves.working.isEmpty()) .85f else .6f)) {
                    ZloEmptyState(
                        title = when {
                            failed -> "Inbox unavailable"
                            filterName != null -> "Nothing in $filterName"
                            else -> "All clear"
                        },
                        subtitle = when {
                            failed -> "Check your connection and pull down to refresh."
                            parked > 0 -> "Nothing needs you right now. $parked snoozed thread${if (parked == 1) "" else "s"} will be back later."
                            shelves.working.isNotEmpty() -> "Nothing needs you right now. Working threads come back here when they finish."
                            else -> "Nothing needs you right now. Start a thread and it'll show up here."
                        },
                        actionLabel = "New thread",
                        onAction = onNewThread,
                    )
                }
            }
            return@LazyColumn
        }

        if (shelves.needsYou.isNotEmpty()) {
            item(key = "h:needs", contentType = "header") {
                SectionHeader("Needs you")
            }
            items(shelves.needsYou, key = { it.key }, contentType = { "needs" }) { item ->
                val node = item.node
                if (node == null) {
                    ThreadRow(null, item.requests.firstOrNull()?.title ?: "Agent request", null, now,
                        item.threadId?.let { { onOpen(it) } }, null, attention = item)
                } else {
                    ThreadCard(node, names[node.row.profileId] ?: node.row.profileId, now,
                        node.threadId in expanded, { onToggleExpanded(node.threadId) }, onOpen, onLongPress,
                        if (item.requests.isEmpty()) preview(node.row, reasons) else null, item)
                }
            }
        }

        fun group(key: String, title: String, nodes: List<InboxThreadNode>, header: Boolean) {
            if (nodes.isEmpty()) return
            if (header) item(key = "h:$key", contentType = "header") { SectionHeader(title) }
            threadCards(key, nodes, names, expanded, now, onToggleExpanded, onOpen, onLongPress, onSettle, reasons,
                showProfile = filterName == null)
        }
        group("pinned", "Pinned", shelves.pinnedBelow, header = true)
        // A lone list needs no title of its own: the screen already says Inbox.
        group("inbox", "Recent", shelves.inboxBelow,
            header = shelves.needsYou.isNotEmpty() || shelves.pinnedBelow.isNotEmpty())
    }
}

/** The folded Working shelf: a count, how long the oldest run has been going, and a chevron. */
@Composable
private fun WorkingShelfRow(working: List<InboxThreadNode>, open: Boolean, now: () -> Long, onToggle: () -> Unit) {
    val c = ZloTheme.colors
    val since = remember(working) { working.mapNotNull { it.row.workingSince }.minOrNull() }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = if (open) "Hide working threads" else "Show working threads", onClick = onToggle)
            .heightIn(min = 48.dp)
            .padding(start = 20.dp, end = 16.dp)
            .semantics { stateDescription = if (open) "Open" else "Folded" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Timelapse, null, Modifier.size(17.dp), tint = c.statusWorking)
        Text("Working", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleSmall,
            color = c.textSecondary)
        Text("${working.size}", Modifier.padding(start = 8.dp).weight(1f),
            style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
        if (since != null) ElapsedText(since, now, c.textSecondary)
        Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null,
            Modifier.padding(start = 6.dp).size(18.dp), tint = c.textSecondary)
    }
}

@Composable
private fun WorkingList(
    shelves: InboxShelves,
    expanded: Set<String>,
    reasons: ReasonPreviewLoader,
    now: () -> Long,
    onToggleExpanded: (String) -> Unit,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (shelves.working.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(.85f)) {
                    ZloEmptyState("Nothing running", "Threads sit here while their turn runs, then come back to the inbox.")
                }
            }
        }
        threadCards("working", shelves.working, shelves.profileNames, expanded, now, onToggleExpanded, onOpen,
            onLongPress, {}, reasons, showProfile = shelves.profileFilter == null, swipeEnabled = false)
    }
}

/**
 * Snoozed or settled threads: one plain line each and a way back. A settled shelf can
 * hold thousands of rows, so the list is lazy and a row is two texts and a button: nothing
 * is fetched for it and nothing is sorted or counted while it draws.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ParkedList(
    nodes: List<InboxThreadNode>,
    names: Map<String, String>,
    snoozed: Boolean,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
    onBringBack: (InboxRow) -> Unit,
) {
    val c = ZloTheme.colors
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (nodes.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(.85f)) {
                    if (snoozed) {
                        ZloEmptyState("Nothing snoozed", "Press and hold a thread to snooze it. It comes back at the time you pick.")
                    } else {
                        ZloEmptyState("Nothing settled yet", "Swipe a thread left to settle it once you're done.")
                    }
                }
            }
        }
        items(nodes, key = { it.threadId }, contentType = { "parked" }) { node ->
            val row = node.row
            val whenText = if (snoozed) {
                row.snoozeUntil?.let { SnoozeTimes.wakeLabel(it, System.currentTimeMillis()) } ?: "Snoozed"
            } else {
                val ago = formatRelativeTime(row.settledAt ?: row.lastActivityAt)
                if (ago.isEmpty()) "Settled" else if (ago == "now") "Settled just now" else "Settled $ago ago"
            }
            Column(Modifier.fillMaxWidth().animateItem(placementSpec = tween(180))) {
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), ZloTheme.hairline, c.hairline)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { onOpen(row.threadId) },
                            onLongClickLabel = "Thread actions",
                            onLongClick = { onLongPress(row) },
                        )
                        .heightIn(min = 64.dp)
                        .padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(row.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                        Text(listOfNotNull(names[row.profileId] ?: row.profileId, whenText, node.subagentSummary?.substringBefore(" · "))
                            .joinToString(" · "), Modifier.padding(top = 2.dp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium,
                            color = c.textSecondary)
                    }
                    TextButton(onClick = { onBringBack(row) }) {
                        Text(if (snoozed) "Wake" else "Unsettle", color = c.textPrimary)
                    }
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
            enabled = swipeEnabled && InboxOrganizer.canSettle(node.row),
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
