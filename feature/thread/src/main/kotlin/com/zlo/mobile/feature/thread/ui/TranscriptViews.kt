package com.zlo.mobile.feature.thread.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.AttachmentView
import com.zlo.mobile.core.model.TaskStatus
import com.zlo.mobile.core.ui.components.EngineBadge
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.thread.NoticeTone
import com.zlo.mobile.feature.thread.ToolActivity
import com.zlo.mobile.feature.thread.ToolStatus
import com.zlo.mobile.feature.thread.TranscriptItem
import com.zlo.mobile.feature.thread.markdown.MarkdownContent

@Composable
internal fun TranscriptItemView(
    item: TranscriptItem,
    onOpenThread: (String) -> Unit,
    onAttachmentClick: (AttachmentView) -> Unit,
) {
    when (item) {
        is TranscriptItem.UserBubble -> UserBubbleView(item, onAttachmentClick)
        is TranscriptItem.AssistantMessage -> AssistantMessageView(item)
        is TranscriptItem.WorkGroup -> WorkGroupView(item)
        is TranscriptItem.SubagentCard -> SubagentCardView(item, onOpenThread)
        is TranscriptItem.SystemNotice -> SystemNoticeView(item)
    }
}

// ------------------------------------------------------------------ user

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserBubbleView(item: TranscriptItem.UserBubble, onAttachmentClick: (AttachmentView) -> Unit) {
    val colors = ZloTheme.colors
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (item.attachments.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.attachments.forEach { att -> AttachmentChip(att, onClick = { onAttachmentClick(att) }) }
                }
            }
            item.text?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        val steer = item.steerAnnotation
        if (steer != null) {
            Spacer(Modifier.size(4.dp))
            Text(
                text = if (steer.waitingToBeRead) "Steer · waiting to be read" else "Steer · read",
                style = MaterialTheme.typography.labelMedium,
                color = if (steer.waitingToBeRead) colors.statusNeedsInput else colors.textTertiary,
            )
        }
        if (item.steerNotices.isNotEmpty()) {
            Spacer(Modifier.size(4.dp))
            Text(
                "Steer delivery not confirmed",
                style = MaterialTheme.typography.labelMedium,
                color = colors.statusNeedsInput,
            )
        }
    }
}

@Composable
internal fun AttachmentChip(att: AttachmentView, onClick: () -> Unit) {
    val colors = ZloTheme.colors
    val isImage = att.mimeType.startsWith("image/")
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceCard.copy(alpha = 0.7f))
            .border(0.5.dp, colors.hairline, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (isImage) Icons.Outlined.Image else Icons.Outlined.AttachFile,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            att.filename ?: att.mimeType.ifBlank { "attachment" },
            style = MaterialTheme.typography.labelMedium,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 160.dp),
        )
        att.sizeBytes?.let {
            Spacer(Modifier.width(6.dp))
            Text(formatBytes(it), style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
        }
    }
}

@Composable
internal fun AttachmentInfoDialog(att: AttachmentView, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(if (att.mimeType.startsWith("image/")) Icons.Outlined.Image else Icons.Outlined.AttachFile, null) },
        title = { Text(att.filename ?: "Attachment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                InfoRow("Type", att.mimeType.ifBlank { "unknown" })
                att.sizeBytes?.let { InfoRow("Size", formatBytes(it)) }
                InfoRow("ID", att.id)
                att.storageKey?.let { InfoRow("Stored as", it) }
                Text(
                    "Previews of sent files open on the ZLO desktop or web app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZloTheme.colors.textTertiary,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.labelLarge, color = ZloTheme.colors.textSecondary, modifier = Modifier.width(76.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = ZloTheme.colors.textPrimary)
    }
}

internal fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

// ------------------------------------------------------------------ assistant

@Composable
private fun AssistantMessageView(item: TranscriptItem.AssistantMessage) {
    Column(Modifier.fillMaxWidth().padding(end = 8.dp)) {
        MarkdownContent(item.markdownBlocks)
        if (item.isStreaming) {
            Spacer(Modifier.size(6.dp))
            StreamingCaret()
        }
    }
}

@Composable
private fun StreamingCaret() {
    val transition = rememberInfiniteTransition(label = "caret")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "caretAlpha",
    )
    Box(
        Modifier
            .size(width = 8.dp, height = 14.dp)
            .alpha(alpha)
            .clip(RoundedCornerShape(2.dp))
            .background(ZloTheme.colors.statusWorking),
    )
}

@Composable
internal fun PulsingDot(color: Color, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 8.dp) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    Box(
        modifier
            .size(size)
            .alpha(alpha)
            .clip(CircleShape)
            .background(color),
    )
}

// ------------------------------------------------------------------ work group

@Composable
private fun WorkGroupView(group: TranscriptItem.WorkGroup) {
    val colors = ZloTheme.colors
    // Expanded while running; collapses itself once the run moves on, unless the user pinned it open.
    var userToggle by rememberSaveable(group.id) { mutableStateOf<Boolean?>(null) }
    val expanded = userToggle ?: group.isRunning
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(0.5.dp, colors.hairline, RoundedCornerShape(12.dp))
            .background(colors.surfaceCard.copy(alpha = 0.55f))
            .animateContentSize(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { userToggle = !expanded }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (group.isRunning) {
                PulsingDot(colors.statusWorking, size = 7.dp)
            } else {
                val failed = group.toolActivities.any { it.status == ToolStatus.FAILED }
                Icon(
                    Icons.Outlined.Build,
                    contentDescription = null,
                    tint = if (failed) colors.statusFailed else colors.textTertiary,
                    modifier = Modifier.size(13.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                group.summaryLabel,
                style = MaterialTheme.typography.labelLarge,
                color = if (group.isRunning) colors.statusWorking else colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = colors.textTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(visible = expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                group.commentaryTexts.forEach { text ->
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                group.toolActivities.forEach { ToolRow(it) }
            }
        }
    }
}

@Composable
private fun ToolRow(tool: ToolActivity) {
    val colors = ZloTheme.colors
    var showOutput by rememberSaveable(tool.key) { mutableStateOf(false) }
    val detail = tool.inputSummary ?: tool.summary
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = tool.outputPreview != null) { showOutput = !showOutput }
            .padding(vertical = 3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (tool.status) {
                ToolStatus.RUNNING -> PulsingDot(colors.statusWorking, size = 6.dp)
                ToolStatus.DONE -> Icon(Icons.Outlined.CheckCircle, null, tint = colors.statusDone, modifier = Modifier.size(12.dp))
                ToolStatus.FAILED -> Icon(Icons.Outlined.ErrorOutline, null, tint = colors.statusFailed, modifier = Modifier.size(12.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                tool.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textPrimary,
            )
            if (detail != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (showOutput && tool.outputPreview != null) {
            Spacer(Modifier.size(4.dp))
            Text(
                tool.outputPreview.take(1_500),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = colors.textSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.codeBg)
                    .padding(8.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ subagent

@Composable
private fun SubagentCardView(item: TranscriptItem.SubagentCard, onOpenThread: (String) -> Unit) {
    val colors = ZloTheme.colors
    val task = item.task
    val statusColor = when (task.status) {
        TaskStatus.STARTING, TaskStatus.RUNNING, TaskStatus.WAITING_CHILDREN -> colors.statusWorking
        TaskStatus.WAITING -> colors.statusLimited
        TaskStatus.COMPLETED -> colors.statusDone
        TaskStatus.FAILED, TaskStatus.INTERRUPTED -> colors.statusFailed
        TaskStatus.CANCELLED, TaskStatus.UNKNOWN -> colors.textTertiary
    }
    val child = task.childThreadId
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, colors.hairline, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = child != null) { child?.let(onOpenThread) },
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (task.status.isLive) PulsingDot(statusColor, size = 8.dp) else Box(
                    Modifier.size(8.dp).clip(CircleShape).background(statusColor),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    task.title.ifBlank { "Subagent" },
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (child != null) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Open subagent thread", tint = colors.textTertiary, modifier = Modifier.size(16.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EngineBadge(task.engineLabel)
                Text(task.status.label, style = MaterialTheme.typography.labelMedium, color = statusColor)
                task.progress?.toolCount?.takeIf { it > 0 }?.let {
                    Text("· $it tools", style = MaterialTheme.typography.labelMedium, color = colors.textTertiary)
                }
            }
            val progress = task.progress
            if (task.status.isLive && progress != null) {
                progress.lastTool?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                progress.latestOutput?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            } else {
                (task.error ?: task.summary)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (task.error != null) colors.statusFailed else colors.textTertiary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ notices

@Composable
private fun SystemNoticeView(item: TranscriptItem.SystemNotice) {
    val colors = ZloTheme.colors
    val (tint, icon) = when (item.tone) {
        NoticeTone.NEUTRAL -> colors.textTertiary to Icons.Outlined.Info
        NoticeTone.WARNING -> colors.statusNeedsInput to Icons.Outlined.WarningAmber
        NoticeTone.ERROR -> colors.statusFailed to Icons.Outlined.ErrorOutline
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(item.text, style = MaterialTheme.typography.bodySmall, color = tint, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}
