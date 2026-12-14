package com.zlo.mobile.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme

@Composable
fun ZloCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier, shape = RoundedCornerShape(Radius.card), color = ZloTheme.colors.surfaceCard,
        contentColor = ZloTheme.colors.textPrimary,
        border = BorderStroke(ZloTheme.hairline, ZloTheme.colors.hairline)) {
        Column(content = content)
    }
}

@Composable
fun ZloChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = ZloTheme.colors
    Surface(selected, onClick, modifier, shape = CircleShape,
        color = if (selected) c.surfaceElevated else Color.Transparent,
        border = BorderStroke(ZloTheme.hairline, if (selected) c.textSecondary else c.borderStrong)) {
        Text(label, Modifier.padding(horizontal = Space.md, vertical = 7.dp),
            color = if (selected) c.textPrimary else c.textSecondary, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun ZloPrimaryButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick, modifier.heightIn(min = 48.dp), enabled, shape = RoundedCornerShape(Radius.field), elevation = null) {
        Text(label)
    }
}

@Composable
fun ZloSecondaryButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp), enabled, shape = RoundedCornerShape(Radius.field),
        border = BorderStroke(ZloTheme.stroke, ZloTheme.colors.borderStrong)) { Text(label) }
}

@Composable
fun ZloTextButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick, modifier.heightIn(min = 48.dp), enabled) { Text(label) }
}

@Composable
fun ZloTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val c = ZloTheme.colors
    OutlinedTextField(value, onValueChange, modifier.fillMaxWidth(), singleLine = true, isError = isError,
        shape = RoundedCornerShape(Radius.field), textStyle = MaterialTheme.typography.bodyMedium,
        leadingIcon = leading, trailingIcon = trailing, placeholder = { Text(placeholder) },
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = c.borderStrong, focusedBorderColor = c.textSecondary,
            unfocusedContainerColor = c.surfaceCard, focusedContainerColor = c.surfaceCard,
        ))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZloSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = ZloTheme.colors.surfaceCanvas,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle(color = ZloTheme.colors.textTertiary) },
        content = content,
    )
}

@Composable
fun ZloNotice(message: String, modifier: Modifier = Modifier, error: Boolean = false) {
    val c = ZloTheme.colors
    Row(modifier.fillMaxWidth().background(if (error) c.statusFailedBg else c.surfaceCard,
        RoundedCornerShape(Radius.field)).padding(Space.md), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        Icon(if (error) Icons.Outlined.ErrorOutline else Icons.Outlined.Info, if (error) "Error" else "Notice",
            Modifier.size(20.dp), tint = if (error) c.danger else c.textSecondary)
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun ZloSkeletonLine(modifier: Modifier = Modifier) {
    Spacer(modifier.height(10.dp).fillMaxWidth().background(ZloTheme.colors.surfaceElevated, CircleShape))
}
