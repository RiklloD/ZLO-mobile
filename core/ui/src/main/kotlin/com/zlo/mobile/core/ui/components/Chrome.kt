package com.zlo.mobile.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme

@Composable
fun ZloTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp)
            .padding(start = if (onBack == null) Space.gutter else Space.xs, end = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun ZloSectionHeader(title: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, color = ZloTheme.colors.textSecondary,
            style = MaterialTheme.typography.titleSmall)
        action()
    }
}

@Composable
fun ZloListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 52.dp).padding(horizontal = Space.lg, vertical = Space.md),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = ZloTheme.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

enum class ZloTab(val label: String, val outline: ImageVector, val filled: ImageVector) {
    Garden("Garden", Icons.Outlined.Spa, Icons.Rounded.Spa),
    Desk("Desk", Icons.Outlined.NotificationsNone, Icons.Rounded.Notifications),
    History("History", Icons.Outlined.History, Icons.Rounded.History),
    Inbox("Inbox", Icons.Outlined.Inbox, Icons.Rounded.Inbox),
    Profiles("Profiles", Icons.Outlined.Folder, Icons.Rounded.Folder),
    Computers("Computers", Icons.Outlined.Computer, Icons.Rounded.Computer),
    ;

    companion object {
        /** Where the computer has Mission Control. */
        val mission = listOf(Garden, Desk, History, Computers)

        /** Where it runs a ZLO from before it. */
        val classic = listOf(Inbox, Profiles, Computers)
    }
}

/** [waiting] is how many decisions stand on the Desk. */
@Composable
fun ZloBottomBar(selected: ZloTab, tabs: List<ZloTab> = ZloTab.mission, waiting: Int = 0, onSelect: (ZloTab) -> Unit) {
    val c = ZloTheme.colors
    Column(Modifier.background(c.shell).navigationBarsPadding()) {
        HorizontalDivider(thickness = ZloTheme.hairline, color = c.borderStrong)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (tab in tabs) {
                val active = tab == selected
                val ink = if (active) c.textPrimary else c.textSecondary
                Column(
                    Modifier.weight(1f).selectable(active, role = Role.Tab) { onSelect(tab) }
                        .heightIn(min = 64.dp).padding(vertical = Space.sm),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.xs, Alignment.CenterVertically),
                ) {
                    val count = if (tab == ZloTab.Desk) waiting else 0
                    BadgedBox(
                        badge = {
                            if (count > 0) Badge(containerColor = c.statusNeedsInput, contentColor = c.surfaceCanvas) {
                                Text(if (count > 99) "99+" else "$count",
                                    Modifier.semantics { contentDescription = "$count waiting on you" })
                            }
                        },
                    ) { Icon(if (active) tab.filled else tab.outline, null, Modifier.size(22.dp), tint = ink) }
                    Text(tab.label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
