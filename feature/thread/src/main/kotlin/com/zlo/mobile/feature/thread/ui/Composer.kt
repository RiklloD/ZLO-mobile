package com.zlo.mobile.feature.thread.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import coil.compose.AsyncImage
import com.zlo.mobile.core.model.CommandDescriptor
import com.zlo.mobile.core.model.ProviderInfo
import com.zlo.mobile.core.ui.components.formatElapsedDuration
import com.zlo.mobile.core.ui.components.shortModelLabel
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.thread.DeliveryKind
import com.zlo.mobile.feature.thread.DeliveryPill
import com.zlo.mobile.feature.thread.PendingAttachment
import com.zlo.mobile.feature.thread.SendMode
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ run status

@Composable
internal fun RunStatusBar(
    isExternal: Boolean,
    polling: Boolean,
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
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val label = buildString {
        append(if (isExternal) "CLI Agent" else "Working")
        if (since != null) append(" · ").append(formatElapsedDuration(since, now))
        if (isExternal && polling) append(" · Polling")
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.statusWorkingBg)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PulsingDot(colors.statusWorking)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = colors.statusWorking, maxLines = 1)
            progressSummary?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (queuedCount > 0) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenQueue)
                    .background(colors.surfaceElevated)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Queue, null, tint = colors.textSecondary, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text("$queuedCount queued", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
            }
            Spacer(Modifier.width(4.dp))
        }
        TextButton(onClick = onStop, enabled = canStop && !stopBusy) {
            Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(16.dp), tint = colors.statusFailed)
            Spacer(Modifier.width(4.dp))
            Text("Stop", color = colors.statusFailed)
        }
    }
}

// ------------------------------------------------------------------ composer

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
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
    modelLabel: String?,
    effort: String?,
    onOpenRoute: () -> Unit,
    suggestions: List<CommandDescriptor>,
    onPickCommand: (CommandDescriptor) -> Unit,
    onSend: (SendMode) -> Unit,
    delivery: DeliveryPill?,
) {
    val colors = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    var sendMenu by remember { mutableStateOf(false) }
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
                LazyColumn(Modifier.heightIn(max = 220.dp)) {
                    items(suggestions, key = { it.name }) { cmd ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onPickCommand(cmd) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Terminal, null, tint = colors.textTertiary, modifier = Modifier.size(15.dp))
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
                .border(0.5.dp, colors.hairline, RoundedCornerShape(20.dp)),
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
                Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                    if (text.isEmpty()) {
                        Text(
                            if (isRunning) "Steer the agent, or long-press send to queue…" else "Message · / for commands",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textTertiary,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyLarge.merge(TextStyle(color = colors.textPrimary)),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 22.dp),
                    )
                }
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
                    ModelPill(modelLabel, effort, onClick = onOpenRoute)
                    Spacer(Modifier.weight(1f))
                    Box {
                        val sendBg = if (canSend) MaterialTheme.colorScheme.primary else colors.surfaceElevated
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(sendBg)
                                .combinedClickable(
                                    enabled = canSend,
                                    onClick = { onSend(SendMode.AUTO) },
                                    onLongClick = {
                                        if (isRunning) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            sendMenu = true
                                        } else {
                                            onSend(SendMode.AUTO)
                                        }
                                    },
                                    onClickLabel = if (isRunning) "Steer running turn" else "Send",
                                    onLongClickLabel = if (isRunning) "Choose steer or queue" else null,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (sending) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Icon(
                                    Icons.AutoMirrored.Outlined.Send,
                                    contentDescription = null,
                                    tint = if (canSend) MaterialTheme.colorScheme.onPrimary else colors.textTertiary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        DropdownMenu(expanded = sendMenu, onDismissRequest = { sendMenu = false }) {
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Queue for next turn")
                                        Text("Runs after the current turn ends", style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
                                    }
                                },
                                leadingIcon = { Icon(Icons.Outlined.Queue, null) },
                                onClick = {
                                    sendMenu = false
                                    onSend(SendMode.QUEUE)
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Steer running turn")
                                        Text("The agent reads it mid-turn", style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
                                    }
                                },
                                leadingIcon = { Icon(Icons.Outlined.Bolt, null) },
                                onClick = {
                                    sendMenu = false
                                    onSend(SendMode.STEER)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliveryBadge(pill: DeliveryPill) {
    val colors = ZloTheme.colors
    val (fg, bg) = when (pill.kind) {
        DeliveryKind.SENT, DeliveryKind.STEERED -> colors.statusDone to colors.statusDoneBg
        DeliveryKind.WAITING, DeliveryKind.QUEUED -> colors.statusWorking to colors.statusWorkingBg
        DeliveryKind.REFUSED -> colors.statusFailed to colors.statusFailedBg
        DeliveryKind.UNCONFIRMED -> colors.statusNeedsInput to colors.statusNeedsInputBg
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
                .background(bg)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun ModelPill(modelLabel: String?, effort: String?, onClick: () -> Unit) {
    val colors = ZloTheme.colors
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .border(0.5.dp, colors.hairline, RoundedCornerShape(999.dp))
            .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            listOfNotNull(modelLabel?.let(::shortModelLabel) ?: "Model", effort).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 180.dp),
        )
        Icon(Icons.Outlined.KeyboardArrowDown, "Switch model", tint = colors.textTertiary, modifier = Modifier.size(16.dp))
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
            Text(formatBytes(att.sizeBytes), style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Outlined.Close, "Remove ${att.filename}", tint = colors.textTertiary, modifier = Modifier.size(14.dp))
        }
    }
}

// ------------------------------------------------------------------ route picker

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun RoutePickerSheet(
    providers: List<ProviderInfo>,
    currentProvider: String?,
    currentModel: String?,
    currentEffort: String?,
    busy: Boolean,
    onApply: (provider: String?, model: String?, effort: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ZloTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var provider by remember(currentProvider, providers) {
        mutableStateOf(currentProvider ?: providers.firstOrNull()?.provider)
    }
    var model by remember(currentModel) { mutableStateOf(currentModel) }
    var effort by remember(currentEffort) { mutableStateOf(currentEffort) }
    val info = providers.firstOrNull { it.provider == provider }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = colors.surfaceCard) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Model for the next turn", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            if (providers.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Loading providers…", color = colors.textSecondary)
                }
            } else {
                SectionLabel("Provider")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    providers.forEach { p ->
                        FilterChip(
                            selected = p.provider == provider,
                            onClick = {
                                if (provider != p.provider) {
                                    provider = p.provider
                                    model = p.models.firstOrNull()
                                    effort = null
                                }
                            },
                            label = { Text(p.name + if (!p.authenticated) " · signed out" else "") },
                        )
                    }
                }
                if (info != null && info.models.isNotEmpty()) {
                    HorizontalDivider(thickness = 0.5.dp, color = colors.hairline)
                    SectionLabel("Model")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        info.models.forEach { m ->
                            FilterChip(
                                selected = m == model,
                                onClick = {
                                    model = m
                                    if (effort != null && effort !in info.effortsForModel(m)) effort = null
                                },
                                label = { Text(shortModelLabel(m)) },
                            )
                        }
                    }
                }
                val efforts = info?.effortsForModel(model).orEmpty()
                if (efforts.isNotEmpty()) {
                    HorizontalDivider(thickness = 0.5.dp, color = colors.hairline)
                    SectionLabel("Effort")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        efforts.forEach { e ->
                            FilterChip(selected = e == effort, onClick = { effort = if (effort == e) null else e }, label = { Text(e) })
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                androidx.compose.material3.Button(
                    onClick = { onApply(provider, model, effort) },
                    enabled = !busy && provider != null,
                ) { Text("Apply") }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = ZloTheme.colors.textTertiary)
}
