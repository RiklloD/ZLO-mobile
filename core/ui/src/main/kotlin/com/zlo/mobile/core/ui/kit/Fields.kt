package com.zlo.mobile.core.ui.kit

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.ui.theme.Motion
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.ZloTheme

/** A field with an outline that is brighter while it is typed in. [quiet] has no outline: the field is the page. */
@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    textStyle: TextStyle = ZloTheme.type.bodyLarge,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    shape: Shape = RoundedCornerShape(Radius.field),
    quiet: Boolean = false,
) {
    val c = ZloTheme.colors
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val edge = when {
        isError -> c.danger
        focused -> c.textSecondary
        else -> c.borderStrong
    }
    BasicTextField(
        value, onValueChange, modifier, enabled = enabled, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
        textStyle = textStyle.merge(TextStyle(color = if (enabled) c.textPrimary else c.textTertiary)),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, visualTransformation = visualTransformation,
        interactionSource = source, cursorBrush = SolidColor(c.textPrimary),
        decorationBox = { field ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (label != null) CompositionLocalProvider(LocalInk provides c.textSecondary, LocalType provides ZloTheme.type.labelMedium, content = label)
                Row(
                    Modifier.heightIn(min = 48.dp).then(if (quiet) Modifier else Modifier.background(c.surfaceCard, shape).border(ZloTheme.stroke, edge, shape))
                        .padding(start = if (leadingIcon != null || quiet) 0.dp else 14.dp, end = if (trailingIcon != null || quiet) 0.dp else 14.dp),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                ) {
                    if (leadingIcon != null) Box(Modifier.size(44.dp, 48.dp), Alignment.Center) {
                        CompositionLocalProvider(LocalInk provides c.textSecondary, content = leadingIcon)
                    }
                    Box(Modifier.weight(1f).padding(vertical = 12.dp), if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                        if (value.isEmpty() && placeholder != null) {
                            CompositionLocalProvider(LocalInk provides c.textSecondary, LocalType provides textStyle, content = placeholder)
                        }
                        field()
                    }
                    if (trailingIcon != null) CompositionLocalProvider(LocalInk provides c.textSecondary, content = trailingIcon)
                }
            }
        },
    )
}

/** Drawn state only: the row around it takes the press. */
@Composable
fun Checkbox(checked: Boolean, enabled: Boolean = true) {
    val c = ZloTheme.colors
    val shape = RoundedCornerShape(Radius.small)
    Box(
        Modifier.size(20.dp).background(if (checked) c.textPrimary else c.surfaceCard, shape)
            .border(ZloTheme.stroke, if (checked) c.textPrimary else c.textTertiary, shape),
        Alignment.Center,
    ) {
        if (checked) Icon(Glyph.Check, null, Modifier.size(14.dp), tint = if (enabled) c.surfaceCanvas else c.textTertiary)
    }
}

@Composable
fun RadioButton(selected: Boolean) {
    val c = ZloTheme.colors
    Box(Modifier.size(20.dp).border(ZloTheme.stroke, if (selected) c.textPrimary else c.textTertiary, CircleShape), Alignment.Center) {
        if (selected) Box(Modifier.size(10.dp).background(c.textPrimary, CircleShape))
    }
}

@Composable
fun Switch(checked: Boolean) {
    val c = ZloTheme.colors
    val x by animateDpAsState(if (checked) 20.dp else 2.dp, tween(Motion.QUICK), label = "switch")
    Box(
        Modifier.size(44.dp, 26.dp).background(if (checked) c.textPrimary else c.surfaceElevated, CircleShape)
            .border(ZloTheme.stroke, if (checked) c.textPrimary else c.borderStrong, CircleShape),
        Alignment.CenterStart,
    ) {
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(x.roundToPx(), 0) }.size(22.dp)
            .background(if (checked) c.surfaceCanvas else c.textSecondary, CircleShape))
    }
}
