package com.zlo.mobile.feature.thread.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.zlo.mobile.core.model.CommandDescriptor
import com.zlo.mobile.core.ui.components.ModelPill
import com.zlo.mobile.core.ui.components.formatElapsedDuration
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.thread.DeliveryKind
import com.zlo.mobile.feature.thread.DeliveryPill
import com.zlo.mobile.feature.thread.PendingAttachment
import com.zlo.mobile.feature.thread.SendMode
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ run status

@Composable
internal fun RunStatusBar(
    since: Long?,
    queuedCount: Int,
    progressSummary: String?,
    stopBusy: Boolean,
    canStop: Boolean,
    onStop: () -> Unit,
    onOpenQueue: () -> Unit,
) {
    val colors = ZloTheme.colors
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        if (since == null) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(colors.statusWorking))
        Text(
            progressSummary?.takeIf { it.isNotBlank() } ?: "Working",
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall, color = colors.textPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        since?.let {
            Text(formatElapsedDuration(it, now), style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary, maxLines = 1)
        }
        if (queuedCount > 0) {
            TextButton(onClick = onOpenQueue, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("$queuedCount queued", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
            }
        }
        TextButton(onClick = onStop, enabled = canStop && !stopBusy, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(16.dp), tint = colors.textPrimary)
            Spacer(Modifier.width(4.dp))
            Text(if (stopBusy) "Stopping…" else "Stop", color = if (canStop) colors.textPrimary else colors.textSecondary)
        }
    }
}

// ------------------------------------------------------------------ composer

@Composable
internal fun ThreadComposer(
    text: String,
    onTextChange: (String) -> Unit,
    attachments: List<PendingAttachment>,
    onRemoveAttachment: (String) -> Unit,
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    sending: Boolean,
    isRunning: Boolean,
    isCommand: Boolean,
    providerId: String?,
    modelLabel: String?,
    effort: String?,
    onOpenRoute: () -> Unit,
    suggestions: List<CommandDescriptor>,
    onPickCommand: (CommandDescriptor) -> Unit,
    onSend: (SendMode) -> Unit,
    delivery: DeliveryPill?,
) {
    val colors = ZloTheme.colors
    var attachMenu by remember { mutableStateOf(false) }
    val canSend = !sending && (text.isNotBlank() || attachments.isNotEmpty())

    Column(Modifier.fillMaxWidth()) {
        AnimatedVisibility(delivery != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            delivery?.let { DeliveryBadge(it) }
        }

        AnimatedVisibility(suggestions.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .border(0.5.dp, colors.hairline, RoundedCornerShape(14.dp)),
            ) {
                LazyColumn(Modifier.heightIn(max = 144.dp)) {
                    items(suggestions, key = { it.name }) { cmd ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPickCommand(cmd) }.heightIn(min = 48.dp)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Terminal, null, tint = colors.textSecondary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("/${cmd.name}", style = MaterialTheme.typography.labelSmall, color = colors.textPrimary)
                                val sub = cmd.usage?.takeIf { it.isNotBlank() } ?: cmd.description
                                if (sub.isNotBlank()) {
                                    Text(sub, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.surfaceCard,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .border(0.5.dp, colors.borderStrong, RoundedCornerShape(20.dp)),
        ) {
            Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                if (attachments.isNotEmpty()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        attachments.forEach { att -> PendingAttachmentChip(att, onRemove = { onRemoveAttachment(att.id) }) }
                    }
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text(
                            if (isRunning) "Add a follow-up…" else "Message or / for commands",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textSecondary,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyLarge.merge(TextStyle(color = colors.textPrimary)),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) { field() } },
                    )
                }
                val live = isRunning && !isCommand
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stacked = live && maxWidth < 362.dp * LocalDensity.current.fontScale
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                IconButton(onClick = { attachMenu = true }) {
                                    Icon(Icons.Outlined.AddCircleOutline, "Attach", tint = colors.textSecondary)
                                }
                                DropdownMenu(expanded = attachMenu, onDismissRequest = { attachMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Photo") },
                                        leadingIcon = { Icon(Icons.Outlined.Image, null) },
                                        onClick = {
                                            attachMenu = false
                                            onPickImage()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("File") },
                                        leadingIcon = { Icon(Icons.Outlined.AttachFile, null) },
                                        onClick = {
                                            attachMenu = false
                                            onPickFile()
                                        },
                                    )
                                }
                            }
                            Box(Modifier.weight(1f)) {
                                ModelPill(providerId, modelLabel, effort, onClick = onOpenRoute)
                            }
                            if (!stacked) SendActions(live, isCommand, canSend, attachments.isEmpty(), sending, onSend)
                        }
                        if (stacked) {
                            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                                SendActions(true, false, canSend, attachments.isEmpty(), sending, onSend)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SendActions(
    live: Boolean,
    command: Boolean,
    canSend: Boolean,
    canQueue: Boolean,
    sending: Boolean,
    onSend: (SendMode) -> Unit,
) {
    val colors = ZloTheme.colors
    if (live) {
        TextButton(onClick = { onSend(SendMode.QUEUE) }, enabled = canSend && canQueue) {
            Text("Queue", color = if (canSend && canQueue) colors.textPrimary else colors.textSecondary)
        }
    }
    val label = if (live) "Steer" else if (command) "Run" else "Send"
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(enabled = canSend, onClickLabel = label, role = Role.Button) {
                onSend(if (live) SendMode.STEER else SendMode.AUTO)
            },
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (canSend) colors.surfaceCanvas else colors.textSecondary
        Box(
            Modifier.background(if (canSend) colors.textPrimary else colors.surfaceElevated, CircleShape)
                .heightIn(min = 36.dp).widthIn(min = 36.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                sending -> CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = ink)
                live || command -> Text(label, Modifier.padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.labelLarge, color = ink)
                else -> Icon(Icons.Outlined.ArrowUpward, label, Modifier.size(20.dp), tint = ink)
            }
        }
    }
}

@Composable
private fun DeliveryBadge(pill: DeliveryPill) {
    val colors = ZloTheme.colors
    val fg = when (pill.kind) {
        DeliveryKind.SENT, DeliveryKind.STEERED -> colors.statusDone
        DeliveryKind.WAITING, DeliveryKind.QUEUED -> colors.statusWorking
        DeliveryKind.REFUSED -> colors.statusFailed
        DeliveryKind.UNCONFIRMED -> colors.statusNeedsInput
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            pill.label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun PendingAttachmentChip(att: PendingAttachment, onRemove: () -> Unit) {
    val colors = ZloTheme.colors
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceElevated)
            .padding(start = 4.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (att.isImage && att.previewUri != null) {
            AsyncImage(
                model = att.previewUri,
                contentDescription = att.filename,
                modifier = Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)),
            )
        } else {
            Icon(Icons.Outlined.AttachFile, null, tint = colors.textSecondary, modifier = Modifier.padding(4.dp).size(16.dp))
        }
        Spacer(Modifier.width(6.dp))
        Column {
            Text(att.filename, style = MaterialTheme.typography.labelMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp))
            Text(formatBytes(att.sizeBytes), style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Close, "Remove ${att.filename}", tint = colors.textSecondary, modifier = Modifier.size(14.dp))
        }
    }
}
