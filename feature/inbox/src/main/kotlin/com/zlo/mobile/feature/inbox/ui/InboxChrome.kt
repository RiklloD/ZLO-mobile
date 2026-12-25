package com.zlo.mobile.feature.inbox.ui

import com.zlo.mobile.core.ui.kit.*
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.model.InboxRow
import com.zlo.mobile.core.model.InboxState
import com.zlo.mobile.core.model.SavedEnvironment
import com.zlo.mobile.core.model.ThreadMoves
import com.zlo.mobile.core.ui.components.ZloActionRow
import com.zlo.mobile.core.ui.components.ZloSheet
import com.zlo.mobile.core.ui.components.formatRelativeTime
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.feature.inbox.domain.SnoozeTimes
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.InboxOrganizer
import com.zlo.mobile.feature.inbox.domain.SnoozeOption
import com.zlo.mobile.feature.inbox.state.ThreadAction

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
                style = ZloTheme.type.labelLarge,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
            if (status !is ConnectionStatus.Live) {
                Text(stateText, style = ZloTheme.type.labelMedium, color = dot, maxLines = 1)
            }
        }
        Icon(
            Glyph.ChevronDown,
            description = "Switch computer",
            tint = c.textTertiary,
            modifier = Modifier.padding(start = 3.dp).size(16.dp),
        )
    }
}

/** Which row's actions, or times to snooze it to, are open, and what is about to be deleted. */
internal class ThreadActionsUiState {
    var sheetRow by mutableStateOf<InboxRow?>(null)
    var snoozeRow by mutableStateOf<InboxRow?>(null)
    var confirmDelete by mutableStateOf<InboxRow?>(null)
}

@Composable
internal fun rememberThreadActionsUiState() = remember { ThreadActionsUiState() }

@Composable
internal fun ThreadActionsHost(state: ThreadActionsUiState, container: AppContainer, onAction: (InboxRow, ThreadAction) -> Unit) {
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
    state.snoozeRow?.let { row ->
        ZloSheet({ state.snoozeRow = null }) {
            SheetTitle(row.displayTitle, "Snooze until")
            SnoozeRow { option ->
                state.snoozeRow = null
                onAction(row, ThreadAction.Snooze(option))
            }
            Spacer(Modifier.height(Space.lg))
        }
    }
    state.confirmDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { state.confirmDelete = null },
            title = { Text("Delete thread?") },
            text = { Text("“${row.displayTitle}” and its history will be deleted on the computer. This can't be undone.") },
            confirmButton = {
                TextButton({
                    state.confirmDelete = null
                    onAction(row, ThreadAction.Delete)
                }) { Text("Delete", color = ZloTheme.colors.statusFailed) }
            },
            dismissButton = { TextButton({ state.confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SheetTitle(title: String, under: String) {
    Column(Modifier.padding(start = Space.gutter, end = Space.gutter, top = Space.xs, bottom = Space.md)) {
        Text(title, style = ZloTheme.type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(under, Modifier.padding(top = 2.dp), style = ZloTheme.type.bodySmall, color = ZloTheme.colors.textSecondary)
    }
}

@Composable
private fun ThreadActionsSheet(
    row: InboxRow,
    otherComputers: List<SavedEnvironment>,
    onContinueOn: (SavedEnvironment) -> Unit,
    onDismiss: () -> Unit,
    onAction: (ThreadAction) -> Unit,
) = ZloSheet(onDismiss) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Space.sm)) {
        SheetTitle(row.displayTitle, sheetSubtitle(row))
        if (row.state != InboxState.SETTLED) {
            SnoozeRow { onAction(ThreadAction.Snooze(it)) }
            Spacer(Modifier.height(Space.sm))
        }
        val pinned = row.state == InboxState.PINNED
        if (row.state == InboxState.SNOOZED) ZloActionRow(Glyph.Sun, "Wake now", { onAction(ThreadAction.Wake) })
        if (row.state == InboxState.SETTLED) ZloActionRow(Glyph.Unarchive, "Move back to Inbox", { onAction(ThreadAction.Unsettle) })
        else if (InboxOrganizer.canSettle(row)) ZloActionRow(Glyph.Archive, "Settle", { onAction(ThreadAction.Settle) })
        ZloActionRow(if (pinned) Glyph.Unpin else Glyph.Pin, if (pinned) "Unpin" else "Pin", { onAction(if (pinned) ThreadAction.Unpin else ThreadAction.Pin) })
        if (InboxOrganizer.isUnread(row)) ZloActionRow(Glyph.CheckAll, "Mark read", { onAction(ThreadAction.MarkRead) })
        // A moved thread continues elsewhere already; it is sent once.
        if (row.movedTo == null) {
            val blocker = ThreadMoves.blocker(row)
            otherComputers.forEach { env -> ZloActionRow(Glyph.Computer, "Continue on ${env.label}", { onContinueOn(env) }, note = blocker, enabled = blocker == null) }
        }
        ZloActionRow(Glyph.Trash, "Delete thread…", { onAction(ThreadAction.Delete) }, ink = ZloTheme.colors.statusFailed)
    }
}

private fun sheetSubtitle(row: InboxRow): String {
    val parts = mutableListOf<String>()
    when (row.state) {
        InboxState.SNOOZED -> parts += row.snoozeUntil?.let { SnoozeTimes.wakeLabel(it, System.currentTimeMillis()) } ?: "Snoozed"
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
private fun SnoozeRow(onPick: (SnoozeOption) -> Unit) {
    val c = ZloTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        SnoozeOption.entries.forEach { option ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(Radius.card)).background(c.surfaceElevated).clickable { onPick(option) }.padding(vertical = Space.md, horizontal = Space.xs),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Glyph.Moon, null, Modifier.size(17.dp), tint = c.textSecondary)
                Text(option.label, style = ZloTheme.type.labelMedium, textAlign = TextAlign.Center)
            }
        }
    }
}
