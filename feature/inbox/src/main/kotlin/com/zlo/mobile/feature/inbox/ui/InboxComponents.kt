package com.zlo.mobile.feature.inbox.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zlo.mobile.core.model.*
import com.zlo.mobile.core.ui.components.*
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxThreadNode
import com.zlo.mobile.feature.inbox.domain.NeedsYouItem
import com.zlo.mobile.feature.inbox.state.InboxBaseViewModel
import kotlinx.coroutines.delay

private const val MAX_INLINE_CHILDREN = 24

/** Wall clock that ticks once per second only while [active] and the screen is started. */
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

/** Runs the screen's live sync while it is started, so changes made on the computer show up here. */
@Composable
internal fun LiveInboxSync(vm: InboxBaseViewModel) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(vm, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.runLiveSync() }
    }
}

@Composable
internal fun statusColor(status: InboxStatus?): Color {
    val c = ZloTheme.colors
    return when (status) {
        InboxStatus.NEEDS_INPUT -> c.statusNeedsInput
        InboxStatus.WORKING, InboxStatus.BACKGROUND -> c.statusWorking
        InboxStatus.DONE, InboxStatus.WOKE -> c.statusDone
        InboxStatus.FAILED, InboxStatus.INTERRUPTED -> c.statusFailed
        InboxStatus.LIMITED -> c.statusLimited
        InboxStatus.STOPPED, InboxStatus.UNKNOWN, null -> c.textTertiary
    }
}

@Composable
internal fun StatusDot(status: InboxStatus?, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    val color = statusColor(status)
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (status == null) color.copy(alpha = 0.45f) else color),
    )
}

/** Only this text recomposes on each tick; the card around it doesn't. */
@Composable
internal fun ElapsedText(since: Long, now: () -> Long, color: Color) {
    Text(
        text = formatElapsedDuration(since, now()),
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
    )
}

@Composable
internal fun ProfileAvatar(name: String, icon: ImageBitmap?, size: Dp = 36.dp) {
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, ZloTheme.colors.hairline, RoundedCornerShape(10.dp)),
        )
    } else {
        ProfileMonogram(name = name, size = size)
    }
}


@Composable
internal fun SectionHeader(title: String, trailing: @Composable () -> Unit = {}) {
    ZloSectionHeader(title, Modifier.padding(start = 20.dp, end = 12.dp, top = 6.dp), trailing)
}

@Composable
internal fun ProfileFilter(
    names: List<Pair<String, String>>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val c = ZloTheme.colors
    Row(
        Modifier.widthIn(max = 186.dp).clickable { open = true }.heightIn(min = 48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(names.firstOrNull { it.first == selected }?.second ?: selected ?: "All profiles",
            Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLarge, color = if (selected == null) c.textSecondary else c.textPrimary)
        Icon(Icons.Rounded.KeyboardArrowDown, "Filter by profile", Modifier.size(18.dp), tint = c.textSecondary)
    }
    if (open) ZloSheet({ open = false }) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
            item { ZloListRow("All profiles", onClick = { onSelect(null); open = false },
                trailing = { if (selected == null) Icon(Icons.Rounded.Check, "Selected") }) }
            items(names.size) { i ->
                val (id, name) = names[i]
                ZloListRow(name, onClick = { onSelect(id); open = false },
                    leading = { ProfileMonogram(name, size = 30.dp) },
                    trailing = { if (selected == id) Icon(Icons.Rounded.Check, "Selected") })
            }
        }
    }
}

@Composable
private fun RunMark(status: InboxStatus?) {
    val (icon, description) = when (status) {
        InboxStatus.NEEDS_INPUT -> Icons.AutoMirrored.Rounded.HelpOutline to "Needs you"
        InboxStatus.WORKING -> Icons.Rounded.Timelapse to "Running"
        InboxStatus.BACKGROUND -> Icons.Rounded.Timelapse to "Running in background"
        InboxStatus.DONE -> Icons.Rounded.CheckCircleOutline to "Done"
        InboxStatus.WOKE -> Icons.Rounded.WbSunny to "Awake"
        InboxStatus.FAILED -> Icons.Rounded.ErrorOutline to "Failed"
        InboxStatus.INTERRUPTED -> Icons.Rounded.PauseCircleOutline to "Interrupted"
        InboxStatus.LIMITED -> Icons.Rounded.Schedule to "Limit reached"
        InboxStatus.STOPPED -> Icons.Rounded.StopCircle to "Stopped"
        else -> Icons.Rounded.ChatBubbleOutline to "Thread"
    }
    Icon(icon, description, Modifier.size(17.dp), tint = statusColor(status))
}

@Composable
internal fun ThreadRow(
    row: InboxRow?,
    title: String,
    profile: String?,
    now: () -> Long,
    onOpen: (() -> Unit)?,
    onActions: (() -> Unit)?,
    modifier: Modifier = Modifier,
    preview: String? = null,
    attention: NeedsYouItem? = null,
    node: InboxThreadNode? = null,
    expanded: Boolean = false,
    onToggle: (() -> Unit)? = null,
    history: Boolean = false,
    showPin: Boolean = true,
) {
    val c = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    val request = attention?.requests?.firstOrNull()
    val status = if (attention != null) InboxStatus.NEEDS_INPUT else row?.status
    val context = listOfNotNull(
        profile,
        when (row?.state) {
            InboxState.PINNED -> if (showPin) "Pinned" else null
            InboxState.SNOOZED -> "Snoozed"
            InboxState.SETTLED -> "Settled"
            else -> null
        },
        if (row?.automation == true) "Automatic" else null,
        if (history) "History" else null,
        if (row?.parentThreadId != null) "Subagent" else null,
    ).joinToString(" · ")
    val description = request?.prompt?.takeIf { it.isNotBlank() }
        ?: request?.title?.takeUnless { it == title } ?: request?.label ?: preview
    Column(modifier.fillMaxWidth().background(c.surfaceCanvas)) {
        HorizontalDivider(Modifier.padding(horizontal = 20.dp), ZloTheme.hairline, c.hairline)
        Row(
            Modifier.fillMaxWidth().combinedClickable(
                enabled = onOpen != null,
                onClick = { onOpen?.invoke() },
                onLongClickLabel = "Thread actions",
                onLongClick = onActions?.let { show ->
                    { haptics.performHapticFeedback(HapticFeedbackType.LongPress); show() }
                },
            ).padding(start = 20.dp, end = 6.dp, top = 12.dp, bottom = 4.dp),
        ) {
            Box(Modifier.padding(top = 3.dp)) { RunMark(status) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (status == null) FontWeight.Normal else FontWeight.SemiBold,
                        color = if (row?.titlePending == true) c.textSecondary else c.textPrimary)
                    Spacer(Modifier.width(8.dp))
                    val since = row?.workingSince
                    Box(Modifier.padding(top = 3.dp, end = 14.dp)) {
                        if (row?.isLiveWorking == true && since != null && attention == null) {
                            ElapsedText(since, now, c.textSecondary)
                        } else if (row != null) {
                            Text(formatRelativeTime(row.lastActivityAt), style = MaterialTheme.typography.labelMedium,
                                color = c.textSecondary)
                        }
                    }
                }
                if (!description.isNullOrBlank()) {
                    Text(description, Modifier.padding(top = 3.dp, end = 14.dp),
                        maxLines = if (attention == null) 1 else 3, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                }
                Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row?.engines?.take(3)?.forEach { engine ->
                        val provider = engine.provider ?: engine.runtimeId
                        ProviderMark(provider, Modifier.semantics { contentDescription = provider }, 15.dp)
                    }
                    Text(context, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                        color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (node != null && node.hasChildren && onToggle != null) {
                        val count = node.descendantCount
                        Row(Modifier.clickable(onClick = onToggle).heightIn(min = 48.dp)
                            .semantics { stateDescription = node.subagentSummary.orEmpty() },
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (count == 1) "1 subagent" else "$count subagents",
                                color = if (node.needsInputChildCount > 0 && profile == null) c.statusNeedsInput else c.textSecondary,
                                style = MaterialTheme.typography.labelMedium)
                            Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                if (expanded) "Hide subagents" else "Show subagents", Modifier.size(18.dp), tint = c.textSecondary)
                        }
                    }
                    if (attention != null && onOpen != null) {
                        val label = when {
                            attention.requests.size > 1 -> "Review ${attention.requests.size} requests"
                            request?.kind == "secret" -> "Add secret"
                            request != null -> "Review"
                            else -> if (preview?.endsWith("?") == true) "Reply" else "Review"
                        }
                        TextButton(onClick = onOpen) { Text(label, color = c.statusNeedsInput) }
                    }
                    if (onActions != null) IconButton(onClick = onActions) {
                        Icon(Icons.Rounded.MoreHoriz, "Actions for $title", tint = c.textSecondary)
                    }
                }
                if (onOpen == null) Text("Review this request on your computer.", Modifier.padding(bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
        }
    }
}

@Composable
internal fun ThreadCard(
    node: InboxThreadNode,
    profileName: String?,
    now: () -> Long,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
    preview: String?,
    attention: NeedsYouItem? = null,
    showPin: Boolean = true,
) {
    Column(Modifier.fillMaxWidth().background(ZloTheme.colors.surfaceCanvas)) {
        ThreadRow(node.row, node.row.displayTitle, profileName, now, { onOpen(node.threadId) },
            { onLongPress(node.row) }, preview = preview, attention = attention,
            node = node, expanded = expanded, onToggle = onToggleExpanded, showPin = showPin)
        AnimatedVisibility(expanded && node.hasChildren,
            enter = expandVertically(tween(160)) + fadeIn(tween(120)),
            exit = shrinkVertically(tween(160)) + fadeOut(tween(120))) {
            Box(Modifier.padding(start = 36.dp, end = 20.dp, bottom = 8.dp)) {
                SubagentTree(node.children, now, onOpen, onLongPress)
            }
        }
    }
}

/** Indented child threads with a hairline tree rail. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SubagentTree(
    children: List<InboxThreadNode>,
    now: () -> Long,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
    depth: Int = 0,
) {
    val c = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth()) {
        children.take(MAX_INLINE_CHILDREN).forEach { child ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = (depth.coerceAtMost(4) * 14).dp)
                    .clip(RoundedCornerShape(8.dp))
                    .combinedClickable(
                        onClick = { onOpen(child.threadId) },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongPress(child.row)
                        },
                    )
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(18.dp)
                        .background(c.hairline),
                )
                Spacer(Modifier.width(10.dp))
                RunMark(child.row.status)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = child.row.displayTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                val since = child.row.workingSince
                when {
                    child.row.isLiveWorking && since != null -> ElapsedText(since, now, c.statusWorking)
                    else -> child.row.engines.firstOrNull()?.let { ProviderMark(it.provider ?: it.runtimeId, size = 16.dp) }
                }
            }
            if (child.hasChildren) {
                SubagentTree(child.children, now, onOpen, onLongPress, depth + 1)
            }
        }
        if (children.size > MAX_INLINE_CHILDREN) {
            Text(
                text = "+${children.size - MAX_INLINE_CHILDREN} more in thread",
                style = MaterialTheme.typography.labelMedium,
                color = c.textTertiary,
                modifier = Modifier.padding(start = 12.dp, top = 4.dp),
            )
        }
    }
}

/**
 * End-to-start swipe only (start-to-end is left free for predictive back). A full
 * swipe calls [onSettle]; the row is removed optimistically by its caller.
 */
@Composable
internal fun SwipeToSettle(
    enabled: Boolean,
    onSettle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val currentOnSettle by rememberUpdatedState(onSettle)
    val haptics = LocalHapticFeedback.current
    // confirmValueChange can be invoked more than once per gesture; settle only once.
    val fired = remember { booleanArrayOf(false) }
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                if (!fired[0]) {
                    fired[0] = true
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnSettle()
                }
                true
            } else {
                false
            }
        },
    )
    val c = ZloTheme.colors
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            val active = state.targetValue == SwipeToDismissBoxValue.EndToStart
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(c.surfaceElevated)
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Settle",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) c.statusDone else c.textSecondary,
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Rounded.Archive,
                    contentDescription = null,
                    tint = if (active) c.statusDone else c.textSecondary,
                )
            }
        },
    ) {
        content()
    }
}


@Composable
internal fun SkeletonList(count: Int = 6) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(32.dp)) {
        repeat(count) { i ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ZloSkeletonLine(Modifier.fillMaxWidth(if (i % 2 == 0) .75f else .55f))
                ZloSkeletonLine(Modifier.fillMaxWidth(.92f))
                ZloSkeletonLine(Modifier.fillMaxWidth(.32f))
            }
        }
    }
}
