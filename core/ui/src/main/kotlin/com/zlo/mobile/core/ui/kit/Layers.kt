package com.zlo.mobile.core.ui.kit

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.zlo.mobile.core.ui.theme.Motion
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.launch

/** The dialog's own window draws nothing of its own: no dimming, no animation, edge to edge. */
@Composable
private fun BareWindow() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    val dark = ZloTheme.colors.dark
    SideEffect {
        window.setDimAmount(0f)
        window.setWindowAnimations(0)
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        // The bars above and below belong to the page under the sheet, not to a black strip of the dialog's.
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
}

private val Bare = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

/** A sheet from the foot of the screen. It follows the finger, and goes with a flick, a tap outside or Back. */
@Composable
fun Sheet(
    onDismiss: () -> Unit,
    /** False while something is on its way that must not be closed over. */
    dismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val gone by rememberUpdatedState(onDismiss)
    val open by rememberUpdatedState(dismissible)
    // 1 is out of sight, 0 is open; the finger's own way comes on top, in pixels.
    val away = remember { Slide(1f) }
    val dragged = remember { Slide() }
    var height by remember { mutableFloatStateOf(1f) }
    fun close() {
        if (open) scope.launch {
            away.animateTo(1f, Motion.STEP)
            gone()
        }
    }
    fun settle(speed: Float) {
        if (open && (dragged.value > height * .28f || speed > 1_400f)) close()
        else scope.launch { dragged.animateTo(0f, Motion.STEP) }
    }
    Dialog(::close, Bare) {
        BareWindow()
        val c = ZloTheme.colors
        LaunchedEffect(Unit) { away.animateTo(0f, Motion.SHEET) }
        val nested = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y >= 0 || dragged.value <= 0f) return Offset.Zero
                    val took = available.y.coerceAtLeast(-dragged.value)
                    dragged.drag(dragged.value + took)
                    return Offset(0f, took)
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
                    dragged.drag(dragged.value + available.y)
                    return Offset(0f, available.y)
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (dragged.value <= 0f) return Velocity.Zero
                    settle(available.y)
                    return available
                }
            }
        }
        Box(
            Modifier.fillMaxSize().drawBehind { drawRect(c.scrim, alpha = (1f - away.value) * (1f - dragged.value / height).coerceIn(0f, 1f)) }
                .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = ::close))
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    .onSizeChanged { height = it.height.coerceAtLeast(1).toFloat() }
                    .graphicsLayer { translationY = away.value * size.height + dragged.value }
                    .clip(RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet))
                    .background(c.surfaceCard)
                    .semantics { dismiss { close(); true } }
                    .draggable(
                        rememberDraggableState { by -> dragged.drag((dragged.value + by).coerceAtLeast(0f)) },
                        Orientation.Vertical, onDragStopped = { settle(it) },
                    )
                    .nestedScroll(nested).navigationBarsPadding().imePadding(),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 6.dp).size(32.dp, 4.dp).background(c.borderStrong, CircleShape))
                CompositionLocalProvider(LocalInk provides c.textPrimary) { content() }
            }
        }
    }
}

@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
) = Dialog(onDismissRequest, Bare) {
    BareWindow()
    val c = ZloTheme.colors
    val shape = RoundedCornerShape(Radius.sheet)
    val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
    Box(
        Modifier.fillMaxSize().background(c.scrim),
        Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = onDismissRequest))
        AnimatedVisibility(shown, Modifier.imePadding().padding(Space.xl), enter = fadeIn(tween(Motion.QUICK)) + scaleIn(tween(Motion.STEP), .96f), exit = fadeOut(tween(Motion.QUICK))) {
            Column(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(shape).background(c.surfaceCard).border(ZloTheme.hairline, c.borderStrong, shape)
                    // A press between the words stays here, and doesn't make them one thing to a screen reader.
                    .pointerInput(Unit) { detectTapGestures {} }
                    .padding(start = Space.xl, end = Space.xl, top = Space.xl, bottom = Space.md),
                verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                CompositionLocalProvider(LocalInk provides c.textPrimary, LocalType provides ZloTheme.type.titleLarge, content = title)
                Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    CompositionLocalProvider(LocalInk provides c.textSecondary, LocalType provides ZloTheme.type.bodyMedium, content = text)
                }
                Row(Modifier.fillMaxWidth(), Arrangement.End) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

/** A menu beside what opened it: under it where there is room, else above. */
@Composable
fun DropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (!expanded) return
    val place = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): androidx.compose.ui.unit.IntOffset {
                val below = anchorBounds.bottom + popupContentSize.height <= windowSize.height
                val left = if (anchorBounds.left + popupContentSize.width <= windowSize.width) anchorBounds.left else anchorBounds.right - popupContentSize.width
                return androidx.compose.ui.unit.IntOffset(left.coerceAtLeast(0), if (below) anchorBounds.bottom else (anchorBounds.top - popupContentSize.height).coerceAtLeast(0))
            }
        }
    }
    Popup(place, onDismissRequest, PopupProperties(focusable = true)) {
        val c = ZloTheme.colors
        val shape = RoundedCornerShape(Radius.card)
        val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
        AnimatedVisibility(shown, enter = fadeIn(tween(Motion.QUICK)) + scaleIn(tween(Motion.QUICK), .96f)) {
            Column(
                Modifier.padding(Space.xs).width(IntrinsicSize.Max).widthIn(min = 180.dp).clip(shape).background(c.surfaceElevated)
                    .border(ZloTheme.hairline, c.borderStrong, shape).padding(vertical = Space.xs),
            ) {
                CompositionLocalProvider(LocalInk provides c.textPrimary, LocalType provides ZloTheme.type.labelLarge) { content() }
            }
        }
    }
}

@Composable
fun DropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    leadingIcon: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
) = Row(
    Modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = Space.lg),
    Arrangement.spacedBy(Space.md), Alignment.CenterVertically,
) {
    leadingIcon?.invoke()
    if (enabled) text() else CompositionLocalProvider(LocalInk provides ZloTheme.colors.textTertiary, content = text)
}

/** Clears the colour behind a full-screen place. */
internal val Clear = Color.Transparent
