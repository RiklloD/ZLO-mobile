package com.zlo.mobile.feature.inbox.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zlo.mobile.core.model.AgentRequestItem
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.InboxStatus
import com.zlo.mobile.core.ui.components.EngineBadge
import com.zlo.mobile.core.ui.components.ProfileMonogram
import com.zlo.mobile.core.ui.components.StatusPill
import com.zlo.mobile.core.ui.components.formatElapsedDuration
import com.zlo.mobile.core.ui.components.formatRelativeTime
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxThreadNode
import com.zlo.mobile.feature.inbox.domain.NeedsYouItem
import com.zlo.mobile.feature.inbox.domain.ProfileChip
import kotlinx.coroutines.delay

internal val CardShape = RoundedCornerShape(14.dp)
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
internal fun SectionHeader(
    title: String,
    count: Int? = null,
    accent: Color = ZloTheme.colors.textTertiary,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            fontWeight = FontWeight.SemiBold,
        )
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = ZloTheme.colors.textTertiary,
            )
        }
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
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
internal fun ProfileTag(name: String) {
    Text(
        text = name,
        style = MaterialTheme.typography.labelMedium,
        color = ZloTheme.colors.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 140.dp),
    )
}

@Composable
internal fun BranchBadge(branch: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ZloTheme.colors.codeBg)
            .border(0.5.dp, ZloTheme.colors.hairline, RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.AutoMirrored.Rounded.CallSplit,
            contentDescription = null,
            tint = ZloTheme.colors.textTertiary,
            modifier = Modifier.size(11.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = branch,
            style = MaterialTheme.typography.labelSmall,
            color = ZloTheme.colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 150.dp),
        )
    }
}

@Composable
internal fun SmallBadge(text: String, fg: Color, bg: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = fg,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
internal fun SubagentBadge() {
    SmallBadge("Subagent", ZloTheme.colors.statusPinned, ZloTheme.colors.statusPinned.copy(alpha = 0.14f))
}

/** Subagent summary line, e.g. "2 subagents · 1 needs you", with an expand chevron. */
@Composable
internal fun SubagentSummary(node: InboxThreadNode, expanded: Boolean, onToggle: () -> Unit) {
    val summary = node.subagentSummary ?: return
    val c = ZloTheme.colors
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (node.needsInputChildCount > 0) c.statusNeedsInput else c.statusWorking),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = summary,
            style = MaterialTheme.typography.labelMedium,
            color = if (node.needsInputChildCount > 0) c.statusNeedsInput else c.textSecondary,
        )
        Icon(
            Icons.Rounded.KeyboardArrowDown,
            contentDescription = if (expanded) "Collapse subagents" else "Expand subagents",
            tint = c.textTertiary,
            modifier = Modifier
                .size(16.dp)
                .rotate(rotation),
        )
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
                    .padding(start = (depth * 14).dp)
                    .clip(RoundedCornerShape(8.dp))
                    .combinedClickable(
                        onClick = { onOpen(child.threadId) },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongPress(child.row)
                        },
                    )
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(18.dp)
                        .background(c.hairline),
                )
                Spacer(Modifier.width(10.dp))
                StatusDot(child.row.status, size = 7.dp)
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
                    child.row.isNeedsInput -> SmallBadge("Needs you", c.statusNeedsInput, c.statusNeedsInputBg)
                    child.row.isLiveWorking && since != null -> ElapsedText(since, now, c.statusWorking)
                    else -> child.row.engines.firstOrNull()?.let { EngineBadge(it.displayLabel) }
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
 * Card for Running Now and Ready & Active. Running cards show the live elapsed
 * timer, engines and worktree branch; Ready cards are a compact two-line row.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ThreadCard(
    node: InboxThreadNode,
    profileName: String?,
    now: () -> Long,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
    modifier: Modifier = Modifier,
    showProfile: Boolean = true,
) {
    val c = ZloTheme.colors
    val row = node.row
    val haptics = LocalHapticFeedback.current
    val running = row.isLiveWorking
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .combinedClickable(
                onClick = { onOpen(row.threadId) },
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress(row)
                },
            ),
        shape = CardShape,
        color = c.surfaceCard,
        border = BorderStroke(
            0.5.dp,
            if (running) c.statusWorking.copy(alpha = 0.35f) else c.hairline,
        ),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = if (node.hasChildren) 6.dp else 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (running) {
                    PulsingDot(c.statusWorking)
                } else {
                    StatusDot(row.status)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = row.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (row.status == InboxStatus.DONE || row.status == InboxStatus.WOKE) {
                        FontWeight.SemiBold
                    } else {
                        FontWeight.Medium
                    },
                    color = if (row.titlePending) c.textTertiary else c.textPrimary,
                    maxLines = if (running) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                val since = row.workingSince
                if (running && since != null) {
                    ElapsedText(since, now, c.statusWorking)
                } else {
                    Text(
                        text = formatRelativeTime(row.lastActivityAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textTertiary,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .padding(start = 18.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (node.isOrphanedSubagent) SubagentBadge()
                val status = row.status
                // WORKING already shows the pulsing dot + live timer, so it gets no pill.
                if (status != null && status != InboxStatus.WORKING && status != InboxStatus.UNKNOWN) {
                    StatusPill(status)
                }
                if (row.state == InboxState.SNOOZED) SmallBadge("Snoozed", c.textSecondary, c.surfaceElevated)
                if (row.automation) SmallBadge("Auto", c.textSecondary, c.surfaceElevated)
                if (showProfile && profileName != null) ProfileTag(profileName)
                val engines = if (running) row.engines.take(3) else row.engines.take(1)
                engines.forEach { EngineBadge(it.displayLabel) }
                row.worktreeBranch?.takeIf { running && it.isNotBlank() }?.let { BranchBadge(it) }
            }
            if (node.hasChildren) {
                Spacer(Modifier.height(2.dp))
                Box(Modifier.padding(start = 12.dp)) {
                    SubagentSummary(node, expanded, onToggleExpanded)
                }
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Box(Modifier.padding(start = 16.dp, top = 2.dp, bottom = 6.dp)) {
                        SubagentTree(node.children, now, onOpen, onLongPress)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PulsingDot(color: Color, size: Dp = 8.dp) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(900), repeatMode = RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    Box(Modifier.size(size + 6.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(size + 6.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.18f * alpha)),
        )
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.55f + 0.45f * alpha)),
        )
    }
}

/** Amber accent card: what the thread or agent is waiting on, right on the card. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NeedsYouCard(
    item: NeedsYouItem,
    reason: String?,
    profileName: String?,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    val row = item.row
    val threadId = item.threadId
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .combinedClickable(
                enabled = threadId != null,
                onClick = { threadId?.let(onOpen) },
                onLongClick = {
                    if (row != null) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPress(row)
                    }
                },
            ),
        shape = CardShape,
        color = c.surfaceCard,
        border = BorderStroke(0.5.dp, c.statusNeedsInput.copy(alpha = 0.45f)),
    ) {
        Row(Modifier.heightIn(min = 64.dp)) {
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .heightIn(min = 64.dp)
                    .background(c.statusNeedsInput),
            )
            Column(
                Modifier
                    .background(c.statusNeedsInputBg.copy(alpha = 0.35f))
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)
                    .fillMaxWidth(),
            ) {
                if (item.parentTitle != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Rounded.CallSplit,
                            contentDescription = null,
                            tint = c.textTertiary,
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = item.parentTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = c.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = row?.displayTitle ?: item.requests.firstOrNull()?.title ?: "Agent request",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (row != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatRelativeTime(row.lastActivityAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = c.textTertiary,
                        )
                    }
                }
                item.requests.firstOrNull()?.let { req ->
                    Spacer(Modifier.height(6.dp))
                    RequestLine(req, extra = item.requests.size - 1)
                } ?: reason?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.isSubagent) SubagentBadge()
                    if (profileName != null) ProfileTag(profileName)
                    row?.engines?.firstOrNull()?.let { EngineBadge(it.displayLabel) }
                    if (row?.state == InboxState.SNOOZED) SmallBadge("Snoozed", c.textSecondary, c.surfaceElevated)
                    item.node?.subagentSummary?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = c.textTertiary, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun RequestLine(req: AgentRequestItem, extra: Int) {
    val c = ZloTheme.colors
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Rounded.Key,
            contentDescription = null,
            tint = c.statusNeedsInput,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Column {
            val headline = buildString {
                append(
                    when (req.kind.lowercase()) {
                        "secret" -> "Asks for a secret"
                        "machine_link", "link" -> "Asks to link a machine"
                        else -> "Asks: ${req.kind.replace('_', ' ')}"
                    },
                )
                req.label?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            }
            Text(
                text = headline,
                style = MaterialTheme.typography.labelLarge,
                color = c.statusNeedsInput,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontFamily = if (req.label != null) FontFamily.Monospace else null,
            )
            val detail = req.prompt ?: req.hint ?: req.title
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (extra > 0) {
                Text("+$extra more request${if (extra > 1) "s" else ""}", style = MaterialTheme.typography.labelMedium, color = c.textTertiary)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PinnedRailCard(
    node: InboxThreadNode,
    profileName: String?,
    onOpen: (String) -> Unit,
    onLongPress: (InboxRow) -> Unit,
) {
    val c = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    val row = node.row
    Surface(
        modifier = Modifier
            .width(184.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = { onOpen(row.threadId) },
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress(row)
                },
            ),
        shape = RoundedCornerShape(12.dp),
        color = c.surfaceCard,
        border = BorderStroke(0.5.dp, c.statusPinned.copy(alpha = 0.35f)),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.isLiveWorking) PulsingDot(c.statusWorking, 6.dp) else StatusDot(row.status, size = 7.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = profileName ?: row.profileId,
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatRelativeTime(row.lastActivityAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textTertiary,
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = row.displayTitle,
                style = MaterialTheme.typography.titleSmall,
                color = c.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.heightIn(min = 36.dp),
            )
            node.subagentSummary?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (node.needsInputChildCount > 0) c.statusNeedsInput else c.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "All" plus recently used profiles; dots show needs-you (amber), running (blue), unread (green). */
@Composable
internal fun ProfileFilterBar(
    chips: List<ProfileChip>,
    selected: String?,
    onSelect: (String?) -> Unit,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterPill(label = "All", selected = selected == null, onClick = { onSelect(null) })
        chips.forEach { chip ->
            FilterPill(
                label = chip.displayName,
                selected = selected == chip.profileId,
                onClick = { onSelect(if (selected == chip.profileId) null else chip.profileId) },
                dot = when {
                    chip.needsInputCount > 0 -> ZloTheme.colors.statusNeedsInput
                    chip.runningCount > 0 -> ZloTheme.colors.statusWorking
                    chip.unreadCount > 0 -> ZloTheme.colors.statusDone
                    else -> null
                },
            )
        }
    }
}

/** Compact pill used for every filter row; lighter than a Material FilterChip. */
@Composable
internal fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    dot: Color? = null,
    count: Int? = null,
) {
    val c = ZloTheme.colors
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) primary.copy(alpha = 0.16f) else c.surfaceCard)
            .border(0.5.dp, if (selected) primary.copy(alpha = 0.6f) else c.hairline, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) primary else c.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 160.dp),
        )
        if (count != null) {
            Spacer(Modifier.width(5.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = c.textTertiary,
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
                    .clip(CardShape)
                    .background(if (active) c.statusDone.copy(alpha = 0.22f) else c.surfaceElevated)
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

/** Placeholder card list shown before the first snapshot arrives. */
@Composable
internal fun SkeletonList(count: Int = 6) {
    val c = ZloTheme.colors
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) { i ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CardShape)
                    .background(c.surfaceCard)
                    .padding(14.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(if (i % 2 == 0) 0.7f else 0.5f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.surfaceElevated),
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .fillMaxWidth(0.35f)
                        .height(9.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.surfaceElevated),
                )
            }
        }
    }
}
