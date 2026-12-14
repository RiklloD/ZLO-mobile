package com.zlo.mobile.feature.thread.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.AttachmentView
import com.zlo.mobile.core.model.TaskStatus
import com.zlo.mobile.core.ui.components.ProviderMark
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
                .background(colors.surfaceElevated)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (item.attachments.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.attachments.forEach { att -> AttachmentChip(att, onClick = { onAttachmentClick(att) }) }
                }
            }
            item.text?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
            }
        }
        val steer = item.steerAnnotation
        if (steer != null) {
            Spacer(Modifier.size(4.dp))
            Text(
                text = if (steer.waitingToBeRead) "Steer · waiting to be read" else "Steer · read",
                style = MaterialTheme.typography.labelMedium,
                color = if (steer.waitingToBeRead) colors.statusNeedsInput else colors.textSecondary,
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
            .clickable(onClick = onClick).heightIn(min = 48.dp)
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
            Text(formatBytes(it), style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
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
                    color = ZloTheme.colors.textSecondary,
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
    MarkdownContent(item.markdownBlocks, Modifier.fillMaxWidth())
}

// ------------------------------------------------------------------ work group

@Composable
private fun WorkGroupView(group: TranscriptItem.WorkGroup) {
    val colors = ZloTheme.colors
    val tools = group.toolActivities
    val summary = when {
        !group.isRunning && tools.isNotEmpty() && tools.all { it.status == ToolStatus.DONE && it.displayName == "read_file" } ->
            if (tools.size == 1) "Read a file" else "Read ${tools.size} files"
        else -> group.summaryLabel.replace('_', ' ')
    }
    var expanded by rememberSaveable(group.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (group.isRunning) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(colors.statusWorking))
            } else {
                val failed = group.toolActivities.any { it.status == ToolStatus.FAILED }
                Icon(
                    Icons.Outlined.Build,
                    contentDescription = null,
                    tint = if (failed) colors.statusFailed else colors.textSecondary,
                    modifier = Modifier.size(13.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                summary,
                style = MaterialTheme.typography.labelLarge,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(160)) + fadeIn(tween(140)),
            exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
        ) {
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                group.commentaryTexts.forEach { text ->
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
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
            .clickable(enabled = tool.outputPreview != null || detail != null) { showOutput = !showOutput }
            .heightIn(min = 48.dp)
            .padding(vertical = 3.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (tool.status) {
                ToolStatus.RUNNING -> Box(Modifier.size(6.dp).clip(CircleShape).background(colors.statusWorking))
                ToolStatus.DONE -> Icon(Icons.Outlined.CheckCircle, null, tint = colors.statusDone, modifier = Modifier.size(12.dp))
                ToolStatus.FAILED -> Icon(Icons.Outlined.ErrorOutline, null, tint = colors.statusFailed, modifier = Modifier.size(12.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                tool.displayName.replace('_', ' ').replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.labelLarge,
                color = colors.textPrimary,
            )
            if (detail != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = if (showOutput) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (showOutput && tool.summary != null && tool.summary != detail) {
            Text(tool.summary, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        if (showOutput && tool.outputPreview != null) {
            Spacer(Modifier.size(4.dp))
            Text(
                tool.outputPreview.take(1_500),
                style = MaterialTheme.typography.labelSmall,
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
        TaskStatus.CANCELLED, TaskStatus.UNKNOWN -> colors.textSecondary
    }
    val child = task.childThreadId
    val activity = if (task.status.isLive) {
        task.progress?.lastTool ?: task.progress?.latestOutput
    } else {
        task.error ?: task.summary
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(enabled = child != null) { child?.let(onOpenThread) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor)
            .semantics { contentDescription = task.status.label })
        ProviderMark(task.provider ?: task.runtime, size = 17.dp)
        val name = task.title.substringBefore(": ").ifBlank { "Subagent" }
        Text(name, Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall, color = colors.textPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(activity ?: task.title.substringAfter(": ", task.status.label), Modifier.weight(1.4f),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodySmall, color = colors.textSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (child != null) {
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Open subagent thread",
                tint = colors.textSecondary, modifier = Modifier.size(16.dp))
        }
    }
}

// ------------------------------------------------------------------ notices

@Composable
private fun SystemNoticeView(item: TranscriptItem.SystemNotice) {
    val colors = ZloTheme.colors
    val (tint, icon) = when (item.tone) {
        NoticeTone.NEUTRAL -> colors.textSecondary to Icons.Outlined.Info
        NoticeTone.WARNING -> colors.statusNeedsInput to Icons.Outlined.WarningAmber
        NoticeTone.ERROR -> colors.statusFailed to Icons.Outlined.ErrorOutline
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(item.text, style = MaterialTheme.typography.bodyMedium, color = tint)
    }
}
