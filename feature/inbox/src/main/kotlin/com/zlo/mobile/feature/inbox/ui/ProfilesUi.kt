package com.zlo.mobile.feature.inbox.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.ProfileCardModel
import com.zlo.mobile.feature.inbox.domain.ProfileSegment
import com.zlo.mobile.feature.inbox.state.ProfileDetailViewModel
import com.zlo.mobile.feature.inbox.state.ProfilesViewModel
import com.zlo.mobile.feature.inbox.state.ThreadAction

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfilesDirectory(
    container: AppContainer,
    onOpenProfile: (String) -> Unit,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onNewThread: (String?) -> Unit,
) {
    val vm: ProfilesViewModel = viewModel { ProfilesViewModel(container) }
    val sections by vm.sections.collectAsStateWithLifecycle()
    val icons by vm.icons.icons.collectAsStateWithLifecycle()
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }

    LaunchedEffect(sections) { sections?.let(vm::requestIcons) }

    Scaffold(
        containerColor = ZloTheme.colors.surfaceCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text("New") },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                expanded = fabExpanded,
                onClick = { onNewThread(null) },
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
            InboxTopBar(container, onOpenHostSwitcher, onOpenSearch, onOpenMonitorSettings = null)
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
                val list = sections
                if (list == null) {
                    SkeletonList()
                    return@PullToRefreshBox
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 112.dp),
                ) {
                    item(key = "title", contentType = "title") {
                        Text(
                            "Profiles",
                            style = MaterialTheme.typography.headlineSmall,
                            color = ZloTheme.colors.textPrimary,
                            modifier = Modifier.padding(start = 20.dp, top = 6.dp, bottom = 2.dp),
                        )
                    }
                    if (list.isEmpty()) {
                        item(key = "empty") {
                            Box(Modifier.fillParentMaxSize(0.8f)) {
                                ZloEmptyState(
                                    title = "No profiles yet",
                                    subtitle = "Profiles you create in ZLO show up here, grouped by section.",
                                )
                            }
                        }
                    }
                    list.forEach { section ->
                        item(key = "h:${section.title}", contentType = "header") {
                            SectionHeader(section.title, section.profiles.size)
                        }
                        items(section.profiles, key = { "p:${it.profileId}" }, contentType = { "profile" }) { profile ->
                            ProfileCard(
                                profile = profile,
                                icon = icons[profile.profileId],
                                onClick = { onOpenProfile(profile.profileId) },
                                onNewThread = { onNewThread(profile.profileId) },
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileCard(
    profile: ProfileCardModel,
    icon: ImageBitmap?,
    onClick: () -> Unit,
    onNewThread: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZloTheme.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .clickable(onClick = onClick),
        shape = CardShape,
        color = c.surfaceCard,
        border = BorderStroke(0.5.dp, c.hairline),
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                ProfileAvatar(profile.displayName, icon, 42.dp)
                val activity = when {
                    profile.needsInputCount > 0 -> c.statusNeedsInput
                    profile.runningCount > 0 -> c.statusWorking
                    else -> null
                }
                if (activity != null) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(0.dp)
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(c.surfaceCard)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(activity),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    profile.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                profile.shortFolder?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    profile.gitBranch?.takeIf { it.isNotBlank() }?.let { BranchBadge(it) }
                    if (profile.needsInputCount > 0) {
                        SmallBadge("${profile.needsInputCount} needs you", c.statusNeedsInput, c.statusNeedsInputBg)
                    }
                    if (profile.runningCount > 0) {
                        SmallBadge("${profile.runningCount} running", c.statusWorking, c.statusWorkingBg)
                    }
                    Text(
                        "${profile.threadCount} thread${if (profile.threadCount == 1L) "" else "s"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textTertiary,
                        maxLines = 1,
                    )
                }
            }
            IconButton(onClick = onNewThread) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surfaceElevated)
                        .border(0.5.dp, c.hairline, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = "New thread in ${profile.displayName}",
                        tint = c.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileDetail(
    container: AppContainer,
    profileId: String,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onNewThread: (String) -> Unit,
) {
    val vm: ProfileDetailViewModel = viewModel(key = "profile-detail:$profileId") {
        ProfileDetailViewModel(container, profileId)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val segment by vm.segment.collectAsStateWithLifecycle()
    val expanded by vm.expanded.collectAsStateWithLifecycle()
    val refreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val actionsUi = rememberThreadActionsUiState()
    val listState = rememberLazyListState()
    val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    var limit by rememberSaveable(segment) { mutableIntStateOf(PAGE_SIZE) }

    InboxMessagesEffect(vm.actions.messages, snackbar, vm::undo)
    val hasLive = state?.nodes?.any { it.row.isLiveWorking || it.runningChildCount > 0 } == true
    val now = rememberTicker(hasLive)
    val c = ZloTheme.colors
    val profile = state?.profile

    Scaffold(
        containerColor = c.surfaceCanvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text("New thread") },
                icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                expanded = fabExpanded,
                onClick = { onNewThread(profileId) },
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
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = c.textPrimary)
                }
                ProfileAvatar(profile?.displayName ?: profileId, null, 34.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        profile?.displayName ?: profileId,
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = listOfNotNull(profile?.shortFolder, profile?.gitBranch?.let { "⎇ $it" })
                        .joinToString("  ·  ")
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            val counts = state?.counts.orEmpty()
            SingleChoiceSegmentedButtonRow(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                ProfileSegment.entries.forEachIndexed { index, seg ->
                    SegmentedButton(
                        selected = seg == segment,
                        onClick = { vm.setSegment(seg) },
                        shape = SegmentedButtonDefaults.itemShape(index, ProfileSegment.entries.size),
                        icon = {},
                    ) {
                        val n = counts[seg]
                        Text(if (n != null && n > 0) "${seg.label} · $n" else seg.label, maxLines = 1)
                    }
                }
            }

            PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
                val s = state
                if (s == null) {
                    SkeletonList()
                    return@PullToRefreshBox
                }
                val openThread: (String) -> Unit = { id ->
                    vm.rowById(id)?.takeIf(InboxOrganizer::isUnread)?.let {
                        vm.actions.perform(it, ThreadAction.MarkRead, announce = false)
                    }
                    onOpenThread(id)
                }
                val longPress: (InboxRow) -> Unit = { actionsUi.sheetRow = it }
                val nodes = if (s.nodes.size > limit) s.nodes.subList(0, limit) else s.nodes
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 112.dp),
                ) {
                    if (s.nodes.isEmpty()) {
                        item(key = "empty") {
                            Box(Modifier.fillParentMaxSize(0.8f)) {
                                ZloEmptyState(
                                    title = when (segment) {
                                        ProfileSegment.ACTIVE -> "No active threads"
                                        ProfileSegment.PINNED -> "Nothing pinned"
                                        ProfileSegment.SETTLED -> "Nothing settled yet"
                                    },
                                    subtitle = when (segment) {
                                        ProfileSegment.ACTIVE -> "Start a thread in ${profile?.displayName ?: "this profile"}."
                                        ProfileSegment.PINNED -> "Long-press a thread and pin it to keep it one tap away."
                                        ProfileSegment.SETTLED -> "Swipe a thread left to settle it once you're done."
                                    },
                                    actionLabel = if (segment == ProfileSegment.ACTIVE) "New thread" else null,
                                    onAction = if (segment == ProfileSegment.ACTIVE) ({ onNewThread(profileId) }) else null,
                                )
                            }
                        }
                    }
                    threadCards(
                        keyPrefix = segment.name,
                        nodes = nodes,
                        names = emptyMap(),
                        expanded = expanded,
                        now = now,
                        onToggleExpanded = vm::toggleExpanded,
                        onOpen = openThread,
                        onLongPress = longPress,
                        onSettle = { vm.perform(it, ThreadAction.Settle) },
                        showProfile = false,
                        swipeEnabled = segment != ProfileSegment.SETTLED,
                    )
                    val remaining = s.nodes.size - nodes.size
                    if (remaining > 0) {
                        item(key = "more") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                androidx.compose.material3.TextButton(onClick = { limit += PAGE_SIZE }) {
                                    Text("Show ${minOf(PAGE_SIZE, remaining)} more · $remaining hidden")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    ThreadActionsHost(actionsUi) { row, action -> vm.perform(row, action) }
}
