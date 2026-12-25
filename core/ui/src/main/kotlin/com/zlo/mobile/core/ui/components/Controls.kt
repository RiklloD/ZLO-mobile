package com.zlo.mobile.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.ui.kit.Button
import com.zlo.mobile.core.ui.kit.Glyph
import com.zlo.mobile.core.ui.kit.Icon
import com.zlo.mobile.core.ui.kit.OutlinedButton
import com.zlo.mobile.core.ui.kit.OutlinedTextField
import com.zlo.mobile.core.ui.kit.Sheet
import com.zlo.mobile.core.ui.kit.Surface
import com.zlo.mobile.core.ui.kit.Text
import com.zlo.mobile.core.ui.kit.TextButton
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme

@Composable
fun ZloCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(modifier, RoundedCornerShape(Radius.card), ZloTheme.colors.surfaceCard, BorderStroke(ZloTheme.hairline, ZloTheme.colors.hairline)) {
        Column(content = content)
    }

@Composable
fun ZloChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = ZloTheme.colors
    Box(modifier.heightIn(min = 48.dp).selectable(selected, null, null, role = Role.Button, onClick = onClick), Alignment.Center) {
        Text(
            label,
            Modifier.clip(CircleShape).background(if (selected) c.textPrimary else Color.Transparent)
                .border(ZloTheme.stroke, if (selected) c.textPrimary else c.borderStrong, CircleShape).padding(horizontal = Space.md, vertical = 7.dp),
            color = if (selected) c.surfaceCanvas else c.textSecondary, style = ZloTheme.type.labelLarge, maxLines = 1,
        )
    }
}

@Composable
fun ZloPrimaryButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    Button(onClick, modifier, enabled) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@Composable
fun ZloSecondaryButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    OutlinedButton(onClick, modifier, enabled) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@Composable
fun ZloTextButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    TextButton(onClick, modifier, enabled) { Text(label) }

@Composable
fun ZloTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) = OutlinedTextField(value, onValueChange, modifier.fillMaxWidth(), singleLine = true, isError = isError,
    textStyle = ZloTheme.type.bodyLarge, leadingIcon = leading, trailingIcon = trailing, placeholder = { Text(placeholder) })

@Composable
fun ZloSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Sheet(onDismiss, content = content)

@Composable
fun ZloNotice(message: String, modifier: Modifier = Modifier, error: Boolean = false) {
    val c = ZloTheme.colors
    Row(modifier.fillMaxWidth().background(if (error) c.statusFailedBg else c.surfaceCard, RoundedCornerShape(Radius.field)).padding(Space.md),
        horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Icon(if (error) Glyph.Alert else Glyph.Info, if (error) "Error" else "Notice", Modifier.size(18.dp), tint = if (error) c.danger else c.textSecondary)
        Text(message, style = ZloTheme.type.bodyMedium)
    }
}

/** A row that leads somewhere or does something: a glyph, words, and what is at its end. */
@Composable
fun ZloActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
    ink: Color = ZloTheme.colors.textPrimary,
    enabled: Boolean = true,
    leads: Boolean = false,
) {
    val c = ZloTheme.colors
    Row(
        modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = Space.gutter, vertical = Space.sm),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        val shown = if (enabled) ink else c.textTertiary
        Icon(icon, null, Modifier.size(19.dp), tint = if (ink == c.textPrimary && enabled) c.textSecondary else shown)
        Column(Modifier.weight(1f)) {
            Text(label, style = ZloTheme.type.bodyLarge, color = shown, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, style = ZloTheme.type.bodySmall, color = c.textSecondary)
        }
        if (leads) Icon(Glyph.ChevronRight, null, Modifier.size(18.dp), tint = c.textTertiary)
    }
}

@Composable
fun ZloSkeletonLine(modifier: Modifier = Modifier) {
    Spacer(modifier.height(10.dp).fillMaxWidth().background(ZloTheme.colors.surfaceElevated, CircleShape))
}
