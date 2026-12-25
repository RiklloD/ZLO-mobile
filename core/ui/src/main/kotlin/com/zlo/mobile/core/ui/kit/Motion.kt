package com.zlo.mobile.core.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.ui.theme.Motion
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

// ------------------------------------------------------------------ words at the foot of the screen

/** One line at a time; a new one takes the place of the old. */
@Stable
class SnackbarHostState {
    internal class Shown(val text: String, val action: String?, val long: Boolean) {
        val pressed = CompletableDeferred<Boolean>()
    }

    private val turn = Mutex()
    internal var current by mutableStateOf<Shown?>(null)
        private set

    /** True when its action was pressed. */
    suspend fun show(text: String, action: String? = null, long: Boolean = false): Boolean {
        current?.pressed?.complete(false)
        return turn.withLock {
            val shown = Shown(text, action, long)
            current = shown
            try {
                withTimeoutOrNull(if (long) 7_000L else 4_000L) { shown.pressed.await() } ?: false
            } finally {
                current = null
            }
        }
    }
}

@Composable
fun SnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val now = state.current
    val last = remember { mutableStateOf<SnackbarHostState.Shown?>(null) }
    if (now != null) last.value = now
    AnimatedVisibility(
        now != null, modifier,
        enter = fadeIn(tween(Motion.QUICK)) + slideInVertically(tween(Motion.STEP)) { it / 3 },
        exit = fadeOut(tween(Motion.QUICK)) + slideOutVertically(tween(Motion.STEP)) { it / 3 },
    ) {
        val shown = last.value ?: return@AnimatedVisibility
        val c = ZloTheme.colors
        val shape = RoundedCornerShape(Radius.card)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm).background(c.surfaceElevated, shape)
                .border(ZloTheme.hairline, c.borderStrong, shape).heightIn(min = 48.dp).padding(start = Space.lg, end = Space.xs)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(shown.text, Modifier.weight(1f).padding(vertical = Space.md), style = ZloTheme.type.bodyMedium, color = c.textPrimary,
                maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (shown.action != null) TextButton({ shown.pressed.complete(true) }) { Text(shown.action) }
            else if (shown.long) IconButton({ shown.pressed.complete(false) }) { Icon(Glyph.Close, "Dismiss", Modifier.size(16.dp), tint = c.textSecondary) }
        }
    }
}

// ------------------------------------------------------------------ dither

private val Bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

/** How lit the dot at a column and row is before it shows, from 0 to 15. */
fun bayer(column: Int, row: Int): Int = Bayer[(row and 3) * 4 + (column and 3)]

/**
 * How far work is, in dots: its own steps, the one it is on half lit. More steps than fit are one field.
 * It moves only when the work does.
 */
@Composable
fun DitherProgress(done: Int, total: Int, ink: Color, modifier: Modifier = Modifier) {
    val rest = ZloTheme.colors.borderStrong
    Canvas(modifier.fillMaxWidth().size(0.dp, 5.dp)) {
        val pitch = 4.dp.toPx()
        val r = 1.05.dp.toPx()
        val columns = ((size.width - 2 * r) / pitch).toInt() + 1
        val gaps = total in 2..24
        for (x in 0 until columns) {
            val at = x.toFloat() * total / columns
            val step = at.toInt()
            if (gaps && x > 0 && ((x - 1).toFloat() * total / columns).toInt() != step) continue
            for (y in 0..1) {
                val lit = step < done || (step == done && bayer(x, y) < 8)
                drawCircle(if (lit) ink else rest, r, Offset(r + x * pitch, r + y * pitch))
            }
        }
    }
}

/** Waiting, in dots: a wave over three by three, eight steps a second, so that it costs next to nothing. */
@Composable
fun DitherSpinner(modifier: Modifier = Modifier, ink: Color = LocalInk.current) {
    var beat by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(125)
            beat++
        }
    }
    Canvas(modifier.size(16.dp)) {
        val pitch = size.minDimension / 3
        for (y in 0..2) for (x in 0..2) {
            val phase = (x + y - beat).mod(5)
            drawCircle(ink.copy(alpha = when (phase) { 0 -> 1f; 1 -> .6f; 4 -> .45f; else -> .18f }), pitch * .3f,
                Offset(pitch * (x + .5f), pitch * (y + .5f)))
        }
    }
}

/** Still water in dots, for a screen with nothing else on it. Ten frames a second, all of it in one draw call a tone. */
@Composable
fun DitherWave(modifier: Modifier = Modifier, ink: Color = LocalInk.current) {
    var beat by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(100)
            beat++
        }
    }
    Canvas(modifier) {
        val pitch = 5.dp.toPx()
        val columns = (size.width / pitch).toInt()
        val rows = (size.height / pitch).toInt()
        val t = beat * .07f
        val lit = ArrayList<Offset>(columns * rows / 2)
        val rest = ArrayList<Offset>(columns * rows)
        for (x in 0..columns) {
            val u = x.toFloat() / columns
            val top = .42f + .16f * sin(u * 5.1f + t) + .09f * sin(u * 11.3f - t * 1.4f)
            for (y in 0..rows) {
                val v = y.toFloat() / rows
                // Bright at the crest, gone at the foot and at both ends.
                val light = if (v < top) 0f else (1f - (v - top) * 1.7f) * (1f - (2 * u - 1).let { it * it * it * it })
                (if (light * 16f > bayer(x, y) + .5f) lit else if (light > .02f) rest else null)?.add(Offset(x * pitch, y * pitch))
            }
        }
        drawPoints(rest, PointMode.Points, ink.copy(alpha = .13f), 2.dp.toPx(), StrokeCap.Round)
        drawPoints(lit, PointMode.Points, ink, 2.2.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun CircularProgressIndicator(modifier: Modifier = Modifier, color: Color = LocalInk.current) = DitherSpinner(modifier, color)

/** Something is being read: a lit band going along a line of dots. */
@Composable
fun LinearProgressIndicator(modifier: Modifier = Modifier, color: Color = ZloTheme.colors.textSecondary) {
    var beat by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60)
            beat++
        }
    }
    val rest = ZloTheme.colors.hairline
    Canvas(modifier.fillMaxWidth().size(0.dp, 3.dp)) {
        val pitch = 5.dp.toPx()
        val columns = (size.width / pitch).toInt()
        val head = (beat * 2) % (columns + 24)
        for (x in 0..columns) drawCircle(if (x in head - 16..head) color else rest, 1.dp.toPx(), Offset(x * pitch, size.height / 2))
    }
}

// ------------------------------------------------------------------ gestures

/** Pull down to read again. */
@Composable
fun PullToRefreshBox(isRefreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val refresh by rememberUpdatedState(onRefresh)
    val pulled = remember { Slide() }
    val full = with(LocalDensity.current) { 64.dp.toPx() }
    LaunchedEffect(isRefreshing) { pulled.animateTo(if (isRefreshing) full * .75f else 0f, Motion.STEP) }
    val nested = remember(full) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0 || pulled.value <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                val took = available.y.coerceAtLeast(-pulled.value)
                pulled.drag(pulled.value + took)
                return Offset(0f, took)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
                val was = pulled.value
                val next = (was + available.y * .45f).coerceAtMost(full * 1.5f)
                if (was < full && next >= full) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                pulled.drag(next)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pulled.value <= 0f) return Velocity.Zero
                if (pulled.value >= full) refresh()
                scope.launch { pulled.animateTo(0f, Motion.STEP) }
                return available
            }
        }
    }
    Box(modifier.clipToBounds().nestedScroll(nested)) {
        Box(Modifier.graphicsLayer { translationY = pulled.value }) { content() }
        if (pulled.value > 0f || isRefreshing) {
            val ink = ZloTheme.colors.textSecondary
            Box(Modifier.align(Alignment.TopCenter).graphicsLayer {
                val far = (pulled.value / full).coerceIn(0f, 1f)
                alpha = far
                translationY = pulled.value / 2 - size.height / 2
            }) { DitherSpinner(Modifier.size(20.dp), ink) }
        }
    }
}

/** What a swipe to one side does. */
class SwipeAction(val label: String, val icon: ImageVector, val ink: Color, /** The row leaves the list with it. */ val leaves: Boolean, val act: () -> Unit)

/** A row that can be swept aside: past a third, or with a flick, it does it. The same actions are there for a screen reader. */
@Composable
fun SwipeRow(left: SwipeAction?, right: SwipeAction?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (left == null && right == null) {
        Box(modifier) { content() }
        return
    }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val x = remember { Slide() }
    var width by remember { mutableFloatStateOf(1f) }
    val toLeft by rememberUpdatedState(left)
    val toRight by rememberUpdatedState(right)
    fun side(at: Float) = if (at < 0) toLeft else if (at > 0) toRight else null
    Box(
        modifier.clipToBounds().onSizeChanged { width = it.width.coerceAtLeast(1).toFloat() }
            .semantics { customActions = listOfNotNull(left, right).map { a -> CustomAccessibilityAction(a.label) { a.act(); true } } }
            .draggable(
                rememberDraggableState { by ->
                    val next = x.value + by
                    val allowed = if (side(next) == null) x.value + by * .12f else next
                    if (abs(x.value) < width / 3 && abs(allowed) >= width / 3) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    x.drag(allowed)
                },
                Orientation.Horizontal,
                onDragStopped = { speed ->
                    val action = side(x.value)
                    val meant = action != null && (abs(x.value) >= width / 3 && speed * x.value >= -300f * abs(x.value) || speed * x.value > 0 && abs(speed) > 1_800f && abs(x.value) > width / 8)
                    if (action != null && meant) {
                        if (action.leaves) x.animateTo(if (x.value < 0) -width else width, Motion.QUICK)
                        action.act()
                        if (!action.leaves) x.animateTo(0f, Motion.STEP) else {
                            // It is back when it didn't get through, or was undone.
                            delay(600)
                            x.drag(0f)
                        }
                    } else x.animateTo(0f, Motion.STEP)
                },
            ),
    ) {
        val shown = side(x.value)
        if (shown != null) Row(
            Modifier.matchParentSize().background(ZloTheme.colors.surfaceCard).padding(horizontal = Space.gutter),
            if (x.value < 0) Arrangement.spacedBy(Space.sm, Alignment.End) else Arrangement.spacedBy(Space.sm),
            Alignment.CenterVertically,
        ) {
            val ink = if (abs(x.value) >= width / 3) shown.ink else ZloTheme.colors.textTertiary
            if (x.value > 0) Icon(shown.icon, null, tint = ink)
            Text(shown.label, style = ZloTheme.type.labelLarge, color = ink)
            if (x.value < 0) Icon(shown.icon, null, tint = ink)
        }
        Box(Modifier.graphicsLayer { translationX = x.value }) { content() }
    }
}
