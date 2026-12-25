package com.zlo.mobile.feature.inbox.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.AttentionItem
import com.zlo.mobile.core.model.AttentionKind
import com.zlo.mobile.core.model.AttentionReply
import com.zlo.mobile.core.model.GardenPlace
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.MissionLedgerRow
import com.zlo.mobile.core.ui.components.DecisionBody
import com.zlo.mobile.core.ui.components.Mark
import com.zlo.mobile.core.ui.components.StatusMark
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.components.asked
import com.zlo.mobile.core.ui.kit.DitherWave
import com.zlo.mobile.core.ui.kit.Glyph
import com.zlo.mobile.core.ui.kit.HorizontalDivider
import com.zlo.mobile.core.ui.kit.Icon
import com.zlo.mobile.core.ui.kit.IconButton
import com.zlo.mobile.core.ui.kit.PullToRefreshBox
import com.zlo.mobile.core.ui.kit.Text
import com.zlo.mobile.core.ui.theme.Motion
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.InboxShelves
import com.zlo.mobile.feature.inbox.domain.InboxThreadNode
import com.zlo.mobile.feature.inbox.domain.ReasonPreview
import com.zlo.mobile.feature.inbox.domain.Shelf
import com.zlo.mobile.feature.inbox.domain.SnoozeTimes
import com.zlo.mobile.feature.inbox.mission.Ask
import com.zlo.mobile.feature.inbox.mission.Home
import com.zlo.mobile.feature.inbox.mission.MissionViewModel
import com.zlo.mobile.feature.inbox.mission.Work
import com.zlo.mobile.feature.inbox.state.InboxHomeViewModel
import com.zlo.mobile.feature.inbox.state.ThreadAction
import java.time.LocalDate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

internal const val PAGE_SIZE = 50

/** More decisions than this are folded to a line each, but for the first. */
private const val OPEN_ASKS = 2
private const val WORKING_SHOWN = 3

@Composable
internal fun InboxHome(
    container: AppContainer,
    mission: MissionViewModel,
    onOpenThread: (String) -> Unit,
    onOpenNova: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenHostSwitcher: () -> Unit,
    onStart: (String?) -> Unit,
    shelfAsked: Shelf?,
    onShelfShown: () -> Unit,
) {
    val vm: InboxHomeViewModel = viewModel { InboxHomeViewModel(container, mission) }
    val shelves by vm.shelves.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val shelf by vm.shelf.collectAsStateWithLifecycle()
    val expanded by vm.expanded.collectAsStateWithLifecycle()
    val refreshing by mission.isRefreshing.collectAsStateWithLifecycle()
    val failed by mission.refreshError.collectAsStateWithLifecycle()
    val kept by vm.cachedInboxLoaded.collectAsStateWithLifecycle()
    val filter by vm.profileFilter.collectAsStateWithLifecycle()
    val sheets = rememberThreadActionsUiState()
    val now = rememberTicker(shelves?.hasRunning == true)

    val actions = remember(mission, onOpenThread) {
        RowActions(
            open = { id ->
                mission.rowById(id)?.takeIf(InboxOrganizer::isUnread)?.let { mission.actions.perform(it, ThreadAction.MarkRead, announce = false) }
                onOpenThread(id)
            },
            sheet = { sheets.sheetRow = it },
            snooze = { sheets.snoozeRow = it },
            perform = mission::perform,
            reasons = mission.reasons,
        )
    }
    // Each shelf is where it was left.
    val lists = Shelf.entries.associateWith { rememberSaveable(it, saver = LazyListState.Saver) { LazyListState() } }
    LaunchedEffect(shelfAsked) {
        val to = shelfAsked ?: return@LaunchedEffect
        if (vm.shelf.value == to) lists.getValue(to).animateScrollToItem(0) else vm.setShelf(to)
        onShelfShown()
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(container, mission, onOpenHostSwitcher, onOpenSearch, onOpenNova)
        if (failed) RefreshError { mission.refresh() }
        PullToRefreshBox(refreshing, { mission.refresh() }, Modifier.weight(1f)) {
            val s = shelves
            val h = home
            if (s == null || h == null || (!kept && s.isInboxEmpty && s.working.isEmpty() && !failed)) {
                Column {
                    Heading(shelf, null, vm::setProfileFilter)
                    SkeletonList()
                }
            } else {
                val heading: LazyListScope.() -> Unit = { item("heading", "heading") { Heading(shelf, s, vm::setProfileFilter) } }
                when (shelf) {
                    Shelf.INBOX -> InboxList(lists.getValue(shelf), heading, h, failed, s, expanded, now, actions, mission, vm::toggleExpanded,
                        onAllWorking = { vm.setShelf(Shelf.WORKING) }, onStart = { onStart(filter) })
                    Shelf.WORKING -> LazyColumn(Modifier.fillMaxSize(), lists.getValue(shelf), Foot) {
                        heading()
                        if (h.working.isEmpty()) empty("Nothing running", "Threads sit here while they work, then come back to the inbox.")
                        homeRows("working", h.working, now, actions, expanded, vm::toggleExpanded)
                    }
                    Shelf.SNOOZED -> LazyColumn(Modifier.fillMaxSize(), lists.getValue(shelf), Foot) {
                        heading()
                        if (s.snoozed.isEmpty()) empty("Nothing snoozed", "Swipe a thread right to put it off. It comes back at the time you pick.")
                        items(s.snoozed, { it.threadId }, { "parked" }) { node ->
                            Parked(node, null, listOfNotNull(s.profileNames[node.row.profileId], node.row.snoozeUntil?.let { SnoozeTimes.wakeLabel(it, System.currentTimeMillis()) }).joinToString(" · "),
                                Glyph.Sun, "Wake ${node.row.displayTitle}", actions) { mission.perform(node.row, ThreadAction.Wake) }
                        }
                    }
                    Shelf.SETTLED -> Settled(lists.getValue(shelf), heading, s, vm, actions, mission)
                }
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(start = Space.md, end = Space.md), verticalAlignment = Alignment.CenterVertically) {
            ShelfTabs(shelves, shelf, vm::setShelf, Modifier.weight(1f))
            StartButton { onStart(filter) }
        }
    }
    ThreadActionsHost(sheets, container, mission::perform)
}

private val Foot = PaddingValues(bottom = 20.dp)

/** Which computer, search, and Nova. */
@Composable
internal fun TopBar(
    container: AppContainer,
    mission: MissionViewModel,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenNova: (String) -> Unit,
    place: GardenPlace = GardenPlace(),
) {
    val c = ZloTheme.colors
    val ui by mission.ui.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { HostPill(container, onOpenHostSwitcher) }
        IconButton(onOpenSearch) { Icon(Glyph.Search, "Search", tint = c.textSecondary) }
        if (ui.map != null) IconButton({ mission.openNova(place, onOpenNova) }) { Icon(Glyph.Nova, "Ask Nova", tint = c.textPrimary) }
    }
}

/** The shelf's name, how many threads it lists, and the profile filter that narrows every shelf. */
@Composable
private fun Heading(shelf: Shelf, shelves: InboxShelves?, onFilter: (String?) -> Unit) {
    val c = ZloTheme.colors
    Row(Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.md, top = Space.xs).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(shelf.label, Modifier.alignByBaseline().semantics { heading() }, style = ZloTheme.type.headlineMedium)
        val count = shelves?.count(shelf) ?: 0
        Text(if (count > 0) "%,d".format(count) else "", Modifier.alignByBaseline().weight(1f).padding(start = 9.dp), style = ZloTheme.type.titleMedium, color = c.textTertiary)
        if (shelves != null && (shelves.profileChips.size > 1 || shelves.profileFilter != null)) {
            Box(Modifier.alignByBaseline()) { ProfileFilter(shelves.profileChips.map { it.profileId to it.displayName }, shelves.profileFilter, onFilter) }
        }
    }
}

private fun LazyListScope.empty(title: String, words: String, action: String? = null, height: Float = .7f, onAction: (() -> Unit)? = null, art: (@Composable () -> Unit)? = null) =
    item("empty", "empty") { Box(Modifier.fillParentMaxWidth().fillParentMaxHeight(height)) { ZloEmptyState(title, words, actionLabel = action, onAction = onAction, art = art) } }

@Composable
private fun InboxList(
    state: LazyListState,
    heading: LazyListScope.() -> Unit,
    home: Home,
    failed: Boolean,
    shelves: InboxShelves,
    expanded: Set<String>,
    now: () -> Long,
    actions: RowActions,
    mission: MissionViewModel,
    onToggle: (String) -> Unit,
    onAllWorking: () -> Unit,
    onStart: () -> Unit,
) {
    val decisions = remember(home.asks) { home.asks.filterIsInstance<Ask.Decision>().map { it.item } }
    // Seen once it is on screen, so that Nova need not nudge.
    LaunchedEffect(decisions) { mission.mission.saw(decisions) }
    // What the person folded or opened; the rest follows how many there are.
    val opened = remember { mutableStateMapOf<String, Boolean>() }

    LazyColumn(Modifier.fillMaxSize(), state, Foot) {
        heading()
        home.near.forEach { ahead ->
            item("day:${ahead.date.dateId}", "day") { Near(ahead) }
        }
        if (home.asks.isNotEmpty()) {
            item("h:asks", "header") { SectionHeader("Needs you", home.asks.size) }
            items(home.asks, { it.key }, { "ask" }) { ask ->
                val at = home.asks.indexOf(ask)
                Column(Modifier.animateItem(fadeInSpec = tween(Motion.QUICK), placementSpec = tween(Motion.STEP), fadeOutSpec = tween(Motion.QUICK))) {
                    when (ask) {
                        is Ask.Decision -> {
                            val open = opened[ask.key] ?: (home.asks.size <= OPEN_ASKS || at == 0)
                            DecisionRow(ask.item, ask.profileName, open, home.fresh, { opened[ask.key] = !open }, { mission.mission.answer(ask.item, it) }) { actions.open(ask.item.threadId) }
                        }
                        is Ask.Waiting -> WaitingRow(ask, actions)
                    }
                    if (at < home.asks.lastIndex) RowRule()
                }
            }
        }
        if (home.news.isNotEmpty()) {
            item("h:news", "header") { SectionHeader("New", home.news.size) }
            homeRows("news", home.news, now, actions, expanded, onToggle)
        }
        if (home.working.isNotEmpty()) {
            val more = home.working.size > WORKING_SHOWN
            item("h:working", "header") {
                SectionHeader("Working", home.working.size) { if (more) ZloTextButton("Show all", onAllWorking) }
            }
            homeRows("working", if (more) home.working.take(WORKING_SHOWN) else home.working, now, actions, expanded, onToggle)
        }
        if (home.pinned.isNotEmpty()) {
            item("h:pinned", "header") { SectionHeader("Pinned") }
            homeRows("pinned", home.pinned, now, actions, expanded, onToggle)
        }
        if (home.earlier.isNotEmpty()) {
            // A lone list needs no title of its own: the screen already says Inbox.
            if (home.asks.isNotEmpty() || home.news.isNotEmpty() || home.working.isNotEmpty() || home.pinned.isNotEmpty())
                item("h:earlier", "header") { SectionHeader("Earlier") }
            homeRows("earlier", home.earlier, now, actions, expanded, onToggle)
        }
        if (home.isClear) {
            val name = shelves.profileFilter?.let { shelves.profileNames[it] ?: it }
            val parked = shelves.snoozed.size
            empty(
                when {
                    failed -> "Inbox unavailable"
                    name != null -> "Nothing in $name"
                    else -> "All clear"
                },
                when {
                    failed -> "Check your connection and pull down to try again."
                    parked > 0 -> "Nothing needs you. ${if (parked == 1) "1 snoozed thread comes" else "$parked snoozed threads come"} back later."
                    home.working.isNotEmpty() -> "Nothing needs you. What is working comes back here when it's done."
                    else -> "Nothing needs you. Hand something over and it shows up here."
                },
                "Start something", if (home.working.isEmpty()) .78f else .5f, onStart,
                art = if (failed || name != null || home.working.isNotEmpty()) null else ({ DitherWave(Modifier.size(260.dp, 120.dp), ZloTheme.colors.textPrimary) }),
            )
        }
    }
}

@Composable
private fun Near(ahead: Work.Ahead) {
    val c = ZloTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(Glyph.Calendar, null, Modifier.size(18.dp).padding(1.dp), tint = c.textSecondary)
        Text("${Work.dayLabel(ahead.day, LocalDate.now())} · ${ahead.date.what}", style = ZloTheme.type.bodyMedium, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A decision in the shape of any other row: what is asked is its title, and it is answered in place. */
@Composable
private fun DecisionRow(
    item: AttentionItem,
    profileName: String?,
    open: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    onAnswer: (AttentionReply) -> Unit,
    onOpen: () -> Unit,
) {
    val c = ZloTheme.colors
    Row(
        Modifier.fillMaxWidth().background(c.surfaceCanvas).clickable(onClickLabel = if (open) "Open the conversation" else "Show", onClick = if (open) onOpen else onToggle)
            .padding(start = Space.gutter, end = Space.gutter, top = 13.dp, bottom = if (open) 16.dp else 13.dp),
    ) {
        StatusMark(if (item.kind.stopped) Mark.STOPPED else Mark.ASKS, Modifier.padding(top = 2.dp, end = 10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(if (item.kind.stopped) item.subagentTitle ?: item.taskTitle ?: item.projectTitle.ifBlank { item.asked } else item.asked, Modifier.weight(1f),
                    style = ZloTheme.type.titleMedium, maxLines = if (open) 6 else 2, overflow = TextOverflow.Ellipsis)
                Text(Work.short(item.raisedAt, System.currentTimeMillis()), Modifier.padding(start = Space.sm, top = 3.dp), style = ZloTheme.type.labelMedium, color = c.textSecondary)
            }
            // Whose it is, and the closest name for where it came up. What stopped says why while it is folded.
            val from = if (item.kind.stopped) listOfNotNull(profileName, if (open) item.asked.takeIf { item.kind == AttentionKind.CHECK_FAILED } else item.why?.let(ReasonPreview::firstProse) ?: item.asked)
                else listOfNotNull(profileName, item.subagentTitle ?: item.taskTitle ?: item.projectTitle.ifBlank { null })
            Text(from.joinToString(" · "), Modifier.padding(top = 2.dp), style = ZloTheme.type.bodySmall, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (open) DecisionBody(item, enabled, onAnswer, Modifier.padding(top = 11.dp))
        }
    }
}

/** It waits, and only its conversation can say more. */
@Composable
private fun WaitingRow(ask: Ask.Waiting, actions: RowActions) {
    val request = ask.item.requests.firstOrNull()
    val row = ask.item.row
    val c = ZloTheme.colors
    val thread = ask.item.threadId
    val words = request?.prompt?.takeIf { it.isNotBlank() } ?: request?.title ?: ask.row?.line
    val asked by androidx.compose.runtime.produceState<String?>(null, row?.threadId, row?.lastActivityAt) { if (words == null && row != null) value = actions.reasons.load(row) }
    Row(Modifier.fillMaxWidth().clickable(thread != null) { thread?.let(actions.open) }.padding(horizontal = Space.gutter, vertical = 13.dp)) {
        StatusMark(Mark.ASKS, Modifier.padding(top = 2.dp, end = 10.dp))
        Column(Modifier.weight(1f)) {
            Text(row?.displayTitle ?: request?.title ?: "Agent request", style = ZloTheme.type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            (words ?: asked)?.let { Text(it, Modifier.padding(top = 2.dp), style = ZloTheme.type.bodyMedium, color = c.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(listOfNotNull(ask.profileName, ask.item.parentTitle).joinToString(" · "), Modifier.weight(1f), style = ZloTheme.type.labelMedium, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val more = ask.item.requests.size
                Text(when {
                    thread == null -> "Answer it on the computer"
                    more > 1 -> "Review $more requests"
                    request?.kind == "secret" -> "Add secret"
                    else -> "Review"
                }, style = ZloTheme.type.labelLarge, color = c.statusNeedsInput)
            }
        }
    }
}

/** Snoozed or settled: two quiet lines and a way back. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Parked(
    node: InboxThreadNode,
    outcome: String?,
    under: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    actions: RowActions,
    onBack: () -> Unit,
) {
    val c = ZloTheme.colors
    Column(Modifier.background(c.surfaceCanvas)) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onLongClickLabel = "Actions", onLongClick = { actions.sheet(node.row) }) { actions.open(node.threadId) }
                .heightIn(min = 60.dp).padding(start = Space.gutter, end = Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(node.row.displayTitle, style = ZloTheme.type.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (outcome != null) Text(outcome, Modifier.padding(top = 1.dp), style = ZloTheme.type.bodyMedium, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (under.isNotEmpty()) Text(under, Modifier.padding(top = 4.dp), style = ZloTheme.type.labelMedium, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onBack) { Icon(icon, label, Modifier.size(18.dp), tint = c.textSecondary) }
        }
        HorizontalDivider(Modifier.padding(horizontal = Space.gutter))
    }
}

/** What was put away, by day, with what came of it. The list is there at once; the words follow a page at a time. */
@Composable
private fun Settled(state: LazyListState, heading: LazyListScope.() -> Unit, shelves: InboxShelves, vm: InboxHomeViewModel, actions: RowActions, mission: MissionViewModel) {
    LaunchedEffect(vm) { vm.readSettled() }
    val days by vm.settled.collectAsStateWithLifecycle()
    LaunchedEffect(state, vm) {
        snapshotFlow { state.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) + 12 } }.distinctUntilChanged().filter { it > 20 }.collect(vm::readSettledTo)
    }
    val today = remember { LocalDate.now() }
    LazyColumn(Modifier.fillMaxSize(), state, Foot) {
        heading()
        if (shelves.settled.isEmpty()) empty("Nothing settled yet", "Swipe a thread left to settle it once you're done with it.")
        days.forEach { (day, all) ->
            item("d:$day", "header") { SectionHeader(Work.dayLabel(day, today)) }
            items(all, { it.first.threadId }, { "parked" }) { (node, told) ->
                Parked(node, told?.let { Work.result(it.outcome, it.outcomeSource) }, under(node, told, shelves), Glyph.Unarchive, "Bring back ${node.row.displayTitle}", actions) {
                    mission.perform(node.row, ThreadAction.Unsettle)
                }
            }
        }
    }
}

private fun under(node: InboxThreadNode, told: MissionLedgerRow?, shelves: InboxShelves): String = listOfNotNull(
    shelves.profileNames[node.row.profileId],
    told?.taskCount?.takeIf { it > 0 }?.let { if (it == 1) "1 task" else "$it tasks" } ?: node.subagentSummary?.substringBefore(" · "),
    told?.changed?.takeIf { it.files > 0 && !it.undone }?.let { "+${it.added} −${it.removed}" },
    told?.made?.firstOrNull()?.name,
).joinToString(" · ")

/**
 * Inbox, Working, Snoozed, Settled: the shelves the desktop deals threads onto, in reach of a thumb.
 * Inbox and Working carry their count, Snoozed only when something is there to come back.
 */
@Composable
private fun ShelfTabs(shelves: InboxShelves?, selected: Shelf, onSelect: (Shelf) -> Unit, modifier: Modifier = Modifier) {
    val c = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    // The mark over the shelf glides to the next one.
    val spots = remember { mutableStateMapOf<Shelf, Pair<Float, Float>>() }
    val (at, wide) = spots[selected] ?: (0f to 0f)
    val x by animateDpAsState(with(density) { at.toDp() }, tween(Motion.STEP), label = "shelf")
    val w by animateDpAsState(with(density) { wide.toDp() }, tween(Motion.STEP), label = "shelf width")
    Row(modifier.selectableGroup().drawBehind { drawRect(c.textPrimary, Offset(x.toPx() + 8.dp.toPx(), 0f), Size((w - 16.dp).toPx().coerceAtLeast(0f), 1.5.dp.toPx())) }) {
        Shelf.entries.forEach { shelf ->
            val active = shelf == selected
            val count = shelves?.count(shelf) ?: 0
            Row(
                Modifier.onGloballyPositioned { spots[shelf] = it.positionInParent().x to it.size.width.toFloat() }
                    .selectable(active, null, null, role = Role.Tab) {
                        if (!active) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(shelf)
                    }.heightIn(min = 54.dp).padding(horizontal = Space.sm),
                Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
            ) {
                Text(shelf.label, maxLines = 1, style = ZloTheme.type.labelLarge, color = if (active) c.textPrimary else c.textSecondary)
                if (count > 0 && shelf != Shelf.SETTLED) Text("$count", maxLines = 1, style = ZloTheme.type.labelSmall, color = if (shelf == Shelf.WORKING) c.statusWorking else c.textSecondary)
            }
        }
    }
}

@Composable
internal fun StartButton(onClick: () -> Unit) {
    val c = ZloTheme.colors
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(Radius.field)).background(c.textPrimary).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
        Icon(Glyph.Plus, "Start something", Modifier.size(22.dp), tint = c.surfaceCanvas)
    }
}
