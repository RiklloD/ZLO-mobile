package com.zlo.mobile.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.ui.kit.Glyph
import com.zlo.mobile.core.ui.kit.HorizontalDivider
import com.zlo.mobile.core.ui.kit.Icon
import com.zlo.mobile.core.ui.kit.IconButton
import com.zlo.mobile.core.ui.kit.Text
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
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = if (onBack == null) Space.gutter else Space.xs, end = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onBack) { Icon(Glyph.Back, "Back") }
        Text(title, Modifier.weight(1f).semantics { heading() }, style = ZloTheme.type.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun ZloSectionHeader(title: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, color = ZloTheme.colors.textSecondary, style = ZloTheme.type.titleSmall)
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
            .heightIn(min = 52.dp).padding(horizontal = Space.gutter, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = ZloTheme.type.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = ZloTheme.type.bodySmall, color = ZloTheme.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

enum class ZloTab(val label: String) {
    Inbox("Inbox"),
    Profiles("Profiles"),
    Computers("Computers"),
    ;

    val icon: ImageVector get() = when (this) {
        Inbox -> Glyph.Inbox
        Profiles -> Glyph.Folder
        Computers -> Glyph.Computer
    }
}

/** [waiting] is how many decisions wait in the inbox. */
@Composable
fun ZloBottomBar(selected: ZloTab, waiting: Int = 0, onSelect: (ZloTab) -> Unit) {
    val c = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    Column(Modifier.background(c.shell).navigationBarsPadding()) {
        HorizontalDivider(color = c.hairline)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (tab in ZloTab.entries) {
                val active = tab == selected
                val ink = if (active) c.textPrimary else c.textTertiary
                Column(
                    Modifier.weight(1f).selectable(active, null, null, role = Role.Tab) {
                        if (!active) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(tab)
                    }.heightIn(min = 58.dp).padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    Box {
                        Icon(tab.icon, null, Modifier.size(21.dp), tint = ink)
                        if (tab == ZloTab.Inbox && waiting > 0) Text(
                            if (waiting > 99) "99+" else "$waiting",
                            Modifier.align(Alignment.TopEnd).padding(start = 26.dp).semantics { contentDescription = "$waiting waiting on you" },
                            style = ZloTheme.type.labelSmall, color = c.statusNeedsInput, maxLines = 1,
                        )
                    }
                    Text(tab.label, color = if (active) c.textPrimary else c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, style = ZloTheme.type.labelMedium)
                }
            }
        }
    }
}
