package com.zlo.mobile.feature.inbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.InboxStatus
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.ThreadMoves
import com.zlo.mobile.core.ui.components.formatRelativeTime
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.SnoozeOption
import com.zlo.mobile.feature.inbox.state.InboxMessage
import com.zlo.mobile.feature.inbox.state.ThreadAction
import com.zlo.mobile.feature.inbox.state.UndoSpec
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.flow.Flow

/** Host label + live connection dot; opens the host switcher. */
@Composable
internal fun HostPill(container: AppContainer, onClick: () -> Unit) {
    val c = ZloTheme.colors
    val status by container.connectionStore.connectionStatus.collectAsStateWithLifecycle()
    val environments by container.connectionStore.environments.collectAsStateWithLifecycle()
    val activeId by container.connectionStore.activeEnvironmentId.collectAsStateWithLifecycle()
    val activeLabel = environments.firstOrNull { it.environmentId == activeId }?.label
    val (dot, label, stateText) = when (val s = status) {
        is ConnectionStatus.Live -> Triple(c.statusDone, s.environment.label, "Live")
        is ConnectionStatus.Connecting -> Triple(c.statusWorking, s.environmentLabel, "Connecting")
        is ConnectionStatus.Reconnecting -> Triple(c.statusNeedsInput, s.environment.label, "Reconnecting")
        is ConnectionStatus.AuthError -> Triple(c.statusFailed, s.environment.label, "Sign-in needed")
        is ConnectionStatus.Error -> Triple(c.statusFailed, s.environment?.label ?: activeLabel, "Offline")
        ConnectionStatus.Disconnected -> Triple(c.textTertiary, activeLabel, "Disconnected")
    }
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        // The name gives way on a narrow phone, never the arrow.
        Column(Modifier.weight(1f, fill = false)) {
            Text(
                text = label ?: "No computer",
                style = MaterialTheme.typography.labelLarge,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
            if (status !is ConnectionStatus.Live) {
                Text(stateText, style = MaterialTheme.typography.labelMedium, color = dot, maxLines = 1)
            }
        }
        Icon(
            Icons.Rounded.KeyboardArrowDown,
            contentDescription = "Switch computer",
            tint = c.textTertiary,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Shows controller messages as snackbars; Undo re-applies the inverse action. */
@Composable
internal fun InboxMessagesEffect(
    messages: Flow<InboxMessage>,
    snackbar: SnackbarHostState,
    onUndo: (UndoSpec) -> Unit,
) {
    val undo by rememberUpdatedState(onUndo)
    LaunchedEffect(messages, snackbar) {
        messages.collect { msg ->
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = msg.text,
                actionLabel = if (msg.undo != null) "Undo" else null,
                withDismissAction = msg.isError,
                duration = if (msg.isError) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) msg.undo?.let(undo)
        }
    }
}

/** Holds which row's action sheet is open plus the delete confirmation. */
internal class ThreadActionsUiState {
    var sheetRow by mutableStateOf<InboxRow?>(null)
    var confirmDelete by mutableStateOf<InboxRow?>(null)
}

@Composable
internal fun rememberThreadActionsUiState() = remember { ThreadActionsUiState() }

@Composable
internal fun ThreadActionsHost(
    state: ThreadActionsUiState,
    container: AppContainer,
    onAction: (InboxRow, ThreadAction) -> Unit,
) {
    state.sheetRow?.let { row ->
        val environments by container.connectionStore.environments.collectAsStateWithLifecycle()
        val activeId by container.connectionStore.activeEnvironmentId.collectAsStateWithLifecycle()
        ThreadActionsSheet(
            row = row,
            otherComputers = environments.filter { it.environmentId != activeId },
            onContinueOn = { env ->
                state.sheetRow = null
                container.repository.moveThread(row.threadId, row.displayTitle, env.environmentId)
            },
            onDismiss = { state.sheetRow = null },
            onAction = { action ->
                state.sheetRow = null
                if (action == ThreadAction.Delete) state.confirmDelete = row else onAction(row, action)
            },
        )
    }
    state.confirmDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { state.confirmDelete = null },
            title = { Text("Delete thread?") },
            text = {
                Text("“${row.displayTitle}” and its history will be deleted on the computer. This can't be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    state.confirmDelete = null
                    onAction(row, ThreadAction.Delete)
                }) {
                    Text("Delete", color = ZloTheme.colors.statusFailed)
                }
            },
            dismissButton = {
                TextButton(onClick = { state.confirmDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThreadActionsSheet(
    row: InboxRow,
    otherComputers: List<SavedEnvironment>,
    onContinueOn: (SavedEnvironment) -> Unit,
    onDismiss: () -> Unit,
    onAction: (ThreadAction) -> Unit,
) {
    val c = ZloTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.surfaceCard,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 12.dp),
        ) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(row.status)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = row.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = sheetSubtitle(row),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textSecondary,
                )
            }
            if (InboxOrganizer.canSettle(row) && !InboxOrganizer.isParked(row)) {
                Text("Swipe left to settle. Press and hold for these actions.",
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = c.hairline, thickness = 0.5.dp)

            val pinned = row.state == InboxState.PINNED
            ActionRow(
                icon = if (pinned) Icons.Outlined.PushPin else Icons.Rounded.PushPin,
                label = if (pinned) "Unpin" else "Pin",
                onClick = { onAction(if (pinned) ThreadAction.Unpin else ThreadAction.Pin) },
            )
            if (row.state == InboxState.SNOOZED) {
                ActionRow(Icons.Rounded.WbSunny, "Wake now", onClick = { onAction(ThreadAction.Wake) })
            }
            if (row.state != InboxState.SETTLED) {
                Text(
                    text = "Snooze",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textSecondary,
                    modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SnoozeOption.entries.forEach { option ->
                        SnoozeTile(option, Modifier.weight(1f)) { onAction(ThreadAction.Snooze(option)) }
                    }
                }
            }
            if (row.state == InboxState.SETTLED) {
                ActionRow(Icons.Rounded.Unarchive, "Move back to Inbox", onClick = { onAction(ThreadAction.Unsettle) })
            } else if (InboxOrganizer.canSettle(row)) {
                ActionRow(Icons.Rounded.Archive, "Settle", onClick = { onAction(ThreadAction.Settle) })
            }
            if (row.status == InboxStatus.DONE || row.status == InboxStatus.WOKE) {
                ActionRow(Icons.Rounded.DoneAll, "Mark read", onClick = { onAction(ThreadAction.MarkRead) })
            }
            // A moved thread continues elsewhere already; it is sent once.
            if (otherComputers.isNotEmpty() && row.movedTo == null) {
                HorizontalDivider(color = c.hairline, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 4.dp))
                val blocker = ThreadMoves.blocker(row)
                otherComputers.forEach { env ->
                    ActionRow(
                        icon = Icons.Rounded.Computer,
                        label = "Continue on ${env.label}",
                        note = blocker,
                        enabled = blocker == null,
                        onClick = { onContinueOn(env) },
                    )
                }
            }
            HorizontalDivider(color = c.hairline, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 4.dp))
            ActionRow(
                icon = Icons.Rounded.DeleteOutline,
                label = "Delete thread…",
                tint = c.statusFailed,
                onClick = { onAction(ThreadAction.Delete) },
            )
        }
    }
}

private fun sheetSubtitle(row: InboxRow): String {
    val parts = mutableListOf<String>()
    when (row.state) {
        InboxState.SNOOZED -> row.snoozeUntil?.let {
            parts += "Snoozed until " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
        } ?: run { parts += "Snoozed" }
        InboxState.SETTLED -> parts += "Settled"
        InboxState.PINNED -> parts += "Pinned"
        else -> Unit
    }
    val rel = formatRelativeTime(row.lastActivityAt)
    if (rel.isNotEmpty()) parts += if (rel == "now") "Active now" else "Active $rel ago"
    row.worktreeBranch?.takeIf { it.isNotBlank() }?.let { parts += it }
    return parts.joinToString(" · ")
}

@Composable
private fun SnoozeTile(option: SnoozeOption, modifier: Modifier, onClick: () -> Unit) {
    val c = ZloTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(c.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(4.dp))
        Text(option.label, style = MaterialTheme.typography.labelMedium, color = c.textPrimary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = ZloTheme.colors.textPrimary,
    note: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val ink = if (enabled) tint else ZloTheme.colors.textSecondary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = ink, fontWeight = FontWeight.Medium)
            if (note != null) {
                Text(note, style = MaterialTheme.typography.bodySmall, color = ZloTheme.colors.textSecondary)
            }
        }
    }
}
