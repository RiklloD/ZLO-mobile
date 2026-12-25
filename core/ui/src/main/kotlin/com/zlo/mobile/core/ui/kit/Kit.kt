package com.zlo.mobile.core.ui.kit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.ui.theme.LocalZloColors
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.launch

/*
 * The app's own small set of controls on Compose foundation. Material isn't in the app: this is
 * what it draws, so it is what ships, and every control answers a press in the same frame.
 */

/** The colour text and icons take when they aren't given one. */
val LocalInk = compositionLocalOf { Color.Black }
val LocalType = compositionLocalOf { TextStyle.Default }

/** A press is a flat wash that is there at once: no ripple to wait for. */
object Press : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 7

    private class Node(private val source: InteractionSource) : androidx.compose.ui.Modifier.Node(), DrawModifierNode,
        CompositionLocalConsumerModifierNode {
        private var held = 0

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect {
                    val was = held
                    when (it) {
                        is PressInteraction.Press -> held++
                        is PressInteraction.Release, is PressInteraction.Cancel -> held--
                    }
                    if ((was > 0) != (held > 0)) invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            if (held > 0) drawRect(currentValueOf(LocalZloColors).pressed)
            drawContent()
        }
    }
}

@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalType.current,
    fontWeight: FontWeight? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign = TextAlign.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
) {
    val ink = color.takeOrElse { style.color.takeOrElse { LocalInk.current } }
    BasicText(text, modifier, shaped(style, fontWeight, fontSize, lineHeight, textAlign), overflow = overflow,
        maxLines = maxLines, minLines = minLines, color = { ink })
}

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalType.current,
    overflow: TextOverflow = TextOverflow.Clip,
    maxLines: Int = Int.MAX_VALUE,
) {
    val ink = color.takeOrElse { style.color.takeOrElse { LocalInk.current } }
    BasicText(text, modifier, style, overflow = overflow, maxLines = maxLines, color = { ink })
}

private fun shaped(style: TextStyle, weight: FontWeight?, size: TextUnit, height: TextUnit, align: TextAlign): TextStyle =
    if (weight == null && size == TextUnit.Unspecified && height == TextUnit.Unspecified && align == TextAlign.Unspecified) style
    else style.merge(TextStyle(fontWeight = weight, fontSize = size, lineHeight = height, textAlign = align))

@Composable
fun Icon(image: ImageVector, description: String?, modifier: Modifier = Modifier, tint: Color = LocalInk.current) =
    Icon(rememberVectorPainter(image), description, modifier, tint)

@Composable
fun Icon(painter: Painter, description: String?, modifier: Modifier = Modifier, tint: Color = LocalInk.current) {
    val named = if (description == null) Modifier else Modifier.semantics {
        contentDescription = description
        role = Role.Image
    }
    // The caller's size wins; without one an icon is 20 dp.
    Box(modifier.then(named).size(20.dp).paint(painter, contentScale = ContentScale.Fit,
        colorFilter = if (tint == Color.Unspecified) null else ColorFilter.tint(tint)))
}

@Composable
fun IconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(
        modifier.size(48.dp).clip(CircleShape).clickable(enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (enabled) content() else Faint(content)
    }
}

/** The one filled round button: send. */
@Composable
fun FilledIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    val c = ZloTheme.colors
    Box(
        modifier.size(48.dp).padding(4.dp).clip(CircleShape).background(if (enabled) c.textPrimary else c.surfaceElevated)
            .clickable(enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalInk provides if (enabled) c.surfaceCanvas else c.textTertiary, content = content)
    }
}

@Composable
private fun Faint(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalInk provides ZloTheme.colors.textTertiary, content = content)

@Composable
fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp),
    content: @Composable RowScope.() -> Unit,
) = Pressable(onClick, modifier, enabled, Color.Transparent, null, if (enabled) ZloTheme.colors.textPrimary else ZloTheme.colors.textTertiary, contentPadding, content)

@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val c = ZloTheme.colors
    Pressable(onClick, modifier, enabled, if (enabled) c.textPrimary else c.surfaceElevated, null,
        if (enabled) c.surfaceCanvas else c.textTertiary, PaddingValues(horizontal = 18.dp), content)
}

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val c = ZloTheme.colors
    Pressable(onClick, modifier, enabled, c.surfaceCard, BorderStroke(ZloTheme.stroke, c.borderStrong),
        if (enabled) c.textPrimary else c.textTertiary, PaddingValues(horizontal = 18.dp), content)
}

@Composable
private fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    fill: Color,
    border: BorderStroke?,
    ink: Color,
    padding: PaddingValues,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.field)
    Row(
        modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(shape).background(fill)
            .then(if (border == null) Modifier else Modifier.border(border, shape))
            .clickable(enabled, role = Role.Button, onClick = onClick).padding(padding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalInk provides ink, LocalType provides ZloTheme.type.labelLarge) { content() }
    }
}

@Composable
fun Surface(
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    color: Color = ZloTheme.colors.surfaceCanvas,
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) = Box(
    modifier.clip(shape).background(color).then(if (border == null) Modifier else Modifier.border(border, shape)),
    propagateMinConstraints = true,
) { content() }

@Composable
fun HorizontalDivider(modifier: Modifier = Modifier, thickness: Dp = ZloTheme.hairline, color: Color = ZloTheme.colors.hairline) =
    Box(modifier.fillMaxWidth().height(thickness).background(color))

/** Bars above and below, and what is between them. The app's root has already kept clear of the system's. */
@Composable
fun Scaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) = androidx.compose.foundation.layout.Column(modifier.background(ZloTheme.colors.surfaceCanvas)) {
    topBar()
    Box(Modifier.weight(1f).fillMaxWidth()) {
        content()
        Box(Modifier.align(Alignment.BottomCenter)) { snackbarHost() }
    }
    bottomBar()
}
