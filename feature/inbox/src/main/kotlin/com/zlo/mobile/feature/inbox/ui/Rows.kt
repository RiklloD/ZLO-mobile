package com.zlo.mobile.feature.inbox.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zlo.mobile.core.model.CodeChange
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.ui.components.Mark
import com.zlo.mobile.core.ui.components.ProfileMonogram
import com.zlo.mobile.core.ui.components.ProviderMark
import com.zlo.mobile.core.ui.components.StatusMark
import com.zlo.mobile.core.ui.components.ZloListRow
import com.zlo.mobile.core.ui.components.ZloSectionHeader
import com.zlo.mobile.core.ui.components.ZloSheet
import com.zlo.mobile.core.ui.components.ZloSkeletonLine
import com.zlo.mobile.core.ui.components.formatElapsedDuration
import com.zlo.mobile.core.ui.components.formatRelativeTime
import com.zlo.mobile.core.ui.components.ink
import com.zlo.mobile.core.ui.components.shortModelLabel
import com.zlo.mobile.core.ui.kit.DitherProgress
import com.zlo.mobile.core.ui.kit.Glyph
import com.zlo.mobile.core.ui.kit.HorizontalDivider
import com.zlo.mobile.core.ui.kit.Icon
import com.zlo.mobile.core.ui.kit.SwipeAction
import com.zlo.mobile.core.ui.kit.SwipeRow
import com.zlo.mobile.core.ui.kit.Text
import com.zlo.mobile.core.ui.kit.TextButton
import com.zlo.mobile.core.ui.theme.Motion
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.mission.HomeRow
import com.zlo.mobile.feature.inbox.mission.SubLine
import com.zlo.mobile.feature.inbox.state.ReasonPreviewLoader
import com.zlo.mobile.feature.inbox.state.ThreadAction
import kotlinx.coroutines.delay

/** Where a row's words begin: past the mark. */
internal val Words = 48.dp
private const val MOST_SUBS = 24

/** What can be done to a row, wherever it is listed. */
internal class RowActions(
    val open: (String) -> Unit,
    val sheet: (InboxRow) -> Unit,
    val snooze: (InboxRow) -> Unit,
    val perform: (InboxRow, ThreadAction) -> Unit,
    val reasons: ReasonPreviewLoader,
)

/** Wall clock that ticks once a second, only while [active] and the screen is in front. */
@Composable
internal fun rememberTicker(active: Boolean): () -> Long {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(active, owner) {
        if (!active) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val t = System.currentTimeMillis()
                now.longValue = t
                delay(1_000L - (t % 1_000L))
            }
        }
    }
    return remember(now) { { now.longValue } }
}

/** Only this text is drawn again on each tick; the row around it isn't. */
@Composable
private fun Elapsed(since: Long, now: () -> Long) =
    Text(formatElapsedDuration(since, now()), style = ZloTheme.type.labelSmall, color = ZloTheme.colors.textSecondary, maxLines = 1)

@Composable
internal fun ProfileAvatar(name: String, icon: ImageBitmap?, size: Dp = 36.dp) {
    if (icon == null) ProfileMonogram(name = name, size = size)
    else Image(icon, null, Modifier.size(size).clip(RoundedCornerShape(28)), contentScale = ContentScale.Crop)
}

@Composable
internal fun SectionHeader(title: String, count: Int = 0, trailing: @Composable () -> Unit = {}) =
    ZloSectionHeader(if (count > 0) "$title  $count" else title, Modifier.padding(start = Space.gutter, end = Space.sm, top = 14.dp), trailing)

@Composable
internal fun ProfileFilter(names: List<Pair<String, String>>, selected: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val c = ZloTheme.colors
    Row(Modifier.widthIn(max = 186.dp).clickable { open = true }.heightIn(min = 48.dp).padding(horizontal = Space.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(names.firstOrNull { it.first == selected }?.second ?: selected ?: "All profiles", Modifier.weight(1f, fill = false), maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = ZloTheme.type.labelLarge, color = if (selected == null) c.textSecondary else c.textPrimary)
        Icon(Glyph.ChevronDown, "Filter by profile", Modifier.padding(start = 2.dp).size(16.dp), tint = c.textSecondary)
    }
    if (open) ZloSheet({ open = false }) {
        val pick: (String?) -> Unit = { onSelect(it); open = false }
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = Space.md)) {
            item { ZloListRow("All profiles", onClick = { pick(null) }, trailing = { if (selected == null) Icon(Glyph.Check, "Selected") }) }
            items(names, key = { it.first }) { (id, name) ->
                ZloListRow(name, onClick = { pick(id) }, leading = { ProfileMonogram(name, size = 28.dp) }, trailing = { if (selected == id) Icon(Glyph.Check, "Selected") })
            }
        }
    }
}

/** A line between rows, from where their words begin. */
@Composable
internal fun RowRule(modifier: Modifier = Modifier) = HorizontalDivider(modifier.padding(start = Words, end = Space.gutter))

/**
 * One thread: what it is, where it stands, and whose it is. Unread work stands out by weight and its
 * mark; what was read lies flat.
 */
@Composable
internal fun HomeRowView(
    item: HomeRow,
    now: () -> Long,
    actions: RowActions,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onToggle: (() -> Unit)? = null,
    /** Words to show in place of its own, as where a search found it. */
    snippet: String? = null,
    context: String? = null,
) {
    val c = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    val row = item.row
    val asked by produceState<String?>(null, item.threadId, row.lastActivityAt, row.status) {
        if (item.readsItself && snippet == null) value = actions.reasons.load(row)
    }
    val line = snippet ?: item.line ?: asked
    val loud = item.mark != Mark.READ && item.mark != Mark.HALTED
    Column(modifier.fillMaxWidth().background(c.surfaceCanvas)) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(
                onClick = { actions.open(item.threadId) },
                onLongClickLabel = "Actions",
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    actions.sheet(row)
                },
            ).padding(start = Space.gutter, end = Space.gutter, top = 13.dp, bottom = 13.dp),
        ) {
            StatusMark(item.mark, Modifier.padding(top = 2.dp, end = 10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(row.displayTitle, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = ZloTheme.type.titleMedium,
                        fontWeight = if (loud) FontWeight.SemiBold else FontWeight.Normal, color = if (row.titlePending) c.textSecondary else c.textPrimary)
                    Row(Modifier.padding(start = Space.sm, top = 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                        if (item.pinned) Icon(Glyph.Pin, "Pinned", Modifier.size(12.dp), tint = c.textTertiary)
                        val since = row.workingSince
                        if (row.isLiveWorking && since != null) Elapsed(since, now)
                        else Text(formatRelativeTime(row.lastActivityAt), style = ZloTheme.type.labelMedium, color = c.textSecondary)
                    }
                }
                if (!line.isNullOrBlank()) Text(line, Modifier.padding(top = 2.dp), maxLines = if (item.mark == Mark.NEW || item.mark == Mark.STOPPED) 2 else 1,
                    overflow = TextOverflow.Ellipsis, style = ZloTheme.type.bodyMedium, color = c.textSecondary)
                item.far?.let { far ->
                    Row(Modifier.padding(top = 9.dp), Arrangement.spacedBy(Space.md), Alignment.CenterVertically) {
                        DitherProgress(far.done, far.total, c.statusWorking, Modifier.weight(1f))
                        Text(far.words, style = ZloTheme.type.labelSmall, color = c.textSecondary)
                    }
                }
                Meta(item, context, expanded, onToggle)
            }
        }
        if (item.subs.isNotEmpty() && onToggle != null) AnimatedVisibility(expanded,
            enter = expandVertically(tween(Motion.STEP)) + fadeIn(tween(Motion.QUICK)), exit = shrinkVertically(tween(Motion.STEP)) + fadeOut(tween(Motion.QUICK))) {
            Column(Modifier.padding(start = Words, bottom = Space.sm)) {
                item.subs.take(MOST_SUBS).forEach { SubRow(it) { actions.open(it.threadId) } }
                if (item.subs.size > MOST_SUBS) Text("${item.subs.size - MOST_SUBS} more in the conversation", Modifier.padding(vertical = Space.sm),
                    style = ZloTheme.type.labelMedium, color = c.textSecondary)
            }
        }
    }
}

/** Whose it is and what it left behind, and the way to the tasks under it. */
@Composable
private fun Meta(item: HomeRow, context: String?, expanded: Boolean, onToggle: (() -> Unit)?) {
    val c = ZloTheme.colors
    val row = item.row
    val whose = listOfNotNull(item.profileName, context, "Automatic".takeIf { row.automation }).joinToString(" · ")
        // A mark alone says little: without a name beside it, it says its model.
        .ifEmpty { row.engines.firstOrNull()?.displayLabel?.let(::shortModelLabel).orEmpty() }
    val hasSubs = item.subs.isNotEmpty() && onToggle != null
    if (whose.isEmpty() && row.engines.isEmpty() && item.changed == null && item.file == null && !hasSubs) return
    Row(Modifier.padding(top = 7.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        row.engines.take(3).forEach { e ->
            // ZLO's own engine needs no mark in ZLO.
            val provider = (e.provider ?: e.runtimeId).takeUnless { it.isBlank() || it == "ironclaw" } ?: return@forEach
            ProviderMark(provider, Modifier.semantics { contentDescription = provider }, 13.dp)
        }
        Text(facts(whose, item.changed, item.file), Modifier.weight(1f), style = ZloTheme.type.labelMedium, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (hasSubs) {
            val asks = item.subs.count { it.mark == Mark.ASKS }
            // The words are small; the place to press is not.
            Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggle!!).padding(start = Space.sm, top = 2.dp, bottom = 2.dp)
                .semantics { stateDescription = if (expanded) "Open" else "Folded" }, Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
                Text(if (item.subs.size == 1) "1 task" else "${item.subs.size} tasks", style = ZloTheme.type.labelMedium, color = if (asks > 0) c.statusNeedsInput else c.textSecondary)
                Icon(if (expanded) Glyph.ChevronUp else Glyph.ChevronDown, if (expanded) "Hide tasks" else "Show tasks", Modifier.size(15.dp), tint = c.textSecondary)
            }
        }
    }
}

@Composable
private fun facts(whose: String, changed: CodeChange?, file: String?) = buildAnnotatedString {
    val c = ZloTheme.colors
    append(whose)
    fun next() {
        if (length > 0) append("  ")
    }
    if (changed != null && (changed.added > 0 || changed.removed > 0)) {
        next()
        withStyle(SpanStyle(color = c.diffAdded)) { append("+${changed.added}") }
        append(" ")
        withStyle(SpanStyle(color = c.diffRemoved)) { append("−${changed.removed}") }
    }
    if (file != null) {
        next()
        append(file)
    }
}

@Composable
private fun SubRow(sub: SubLine, onOpen: () -> Unit) {
    val c = ZloTheme.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 48.dp).padding(end = Space.gutter, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        StatusMark(sub.mark, size = 15.dp)
        Column(Modifier.weight(1f)) {
            Text(sub.title, style = ZloTheme.type.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub.line?.let { Text(it, style = ZloTheme.type.bodySmall, color = if (sub.mark == Mark.ASKS) sub.mark.ink() else c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        sub.provider?.let { ProviderMark(it, size = 14.dp) }
    }
}

/** Rows that go with a sweep: left settles, right puts off till later. */
internal fun LazyListScope.homeRows(
    group: String,
    rows: List<HomeRow>,
    now: () -> Long,
    actions: RowActions,
    expanded: Set<String>,
    onToggle: (String) -> Unit,
) = items(rows, key = { "$group:${it.threadId}" }, contentType = { "row" }) { item ->
    val c = ZloTheme.colors
    val can = InboxOrganizer.canSettle(item.row) && !InboxOrganizer.isSettled(item.row)
    Column(Modifier.animateItem(fadeInSpec = tween(Motion.QUICK), placementSpec = tween(Motion.STEP), fadeOutSpec = tween(Motion.QUICK))) {
        SwipeRow(
            left = if (can) SwipeAction("Settle", Glyph.Archive, c.statusDone, leaves = true) { actions.perform(item.row, ThreadAction.Settle) } else null,
            right = if (InboxOrganizer.isParked(item.row)) null else SwipeAction("Snooze", Glyph.Moon, c.textPrimary, leaves = false) { actions.snooze(item.row) },
        ) { HomeRowView(item, now, actions, expanded = item.threadId in expanded, onToggle = { onToggle(item.threadId) }) }
        if (item !== rows.last()) RowRule()
    }
}

@Composable
internal fun SkeletonList(count: Int = 6) {
    Column(Modifier.padding(start = Words, end = Space.gutter, top = Space.lg), Arrangement.spacedBy(Space.xxl)) {
        repeat(count) { i ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ZloSkeletonLine(Modifier.fillMaxWidth(if (i % 2 == 0) .75f else .55f))
                ZloSkeletonLine(Modifier.fillMaxWidth(.92f))
                ZloSkeletonLine(Modifier.fillMaxWidth(.32f))
            }
        }
    }
}

@Composable
internal fun RefreshError(retry: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.sm), verticalAlignment = Alignment.CenterVertically) {
        Text("Couldn’t refresh. This is what the phone kept.", Modifier.weight(1f), style = ZloTheme.type.bodySmall, color = ZloTheme.colors.statusFailed)
        TextButton(retry) { Text("Try again") }
    }
}

internal val Transparent = Color.Transparent
