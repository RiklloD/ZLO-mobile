package com.zlo.mobile.feature.inbox.mission

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zlo.mobile.core.model.CodeChange
import com.zlo.mobile.core.model.MadeFile
import com.zlo.mobile.core.ui.components.ZloEmptyState
import com.zlo.mobile.core.ui.components.ZloNotice
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.ui.ProfileAvatar
import com.zlo.mobile.feature.inbox.ui.RefreshError
import com.zlo.mobile.feature.inbox.ui.SkeletonList
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Now, to the half minute: the garden speaks in minutes, and only while it is looked at. */
@Composable
internal fun rememberMinute(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(30_000)
            }
        }
    }
    return now
}

@Composable
internal fun signColor(sign: Sign): Color {
    val c = ZloTheme.colors
    return when (sign) {
        Sign.ASKS -> c.statusNeedsInput
        Sign.BROKEN -> c.statusFailed
        Sign.NEWS -> c.textPrimary
        Sign.WORKING -> c.statusWorking
        Sign.STILL -> c.textSecondary
    }
}

/** Each sign has a shape of its own, so none is told by its colour alone. */
private fun DrawScope.moon(sign: Sign, at: Offset, r: Float, ink: Color, ground: Color) {
    val line = r * .34f
    // It covers the ring it stands on.
    drawCircle(ground, r * 1.5f, at)
    when (sign) {
        Sign.ASKS -> {
            drawCircle(ink, r, at)
            drawCircle(ink.copy(alpha = .4f), r * 1.5f, at, style = Stroke(line))
        }
        Sign.BROKEN -> {
            val d = r * .8f
            drawLine(ink, at + Offset(-d, -d), at + Offset(d, d), line * 1.6f, StrokeCap.Round)
            drawLine(ink, at + Offset(-d, d), at + Offset(d, -d), line * 1.6f, StrokeCap.Round)
        }
        Sign.NEWS -> drawCircle(ink, r, at)
        Sign.WORKING -> {
            drawCircle(ink.copy(alpha = .3f), r - line / 2, at, style = Stroke(line))
            drawArc(ink, -90f, 250f, false, at - Offset(r - line / 2, r - line / 2),
                androidx.compose.ui.geometry.Size((r - line / 2) * 2, (r - line / 2) * 2), style = Stroke(line, cap = StrokeCap.Round))
        }
        Sign.STILL -> drawCircle(ink.copy(alpha = .6f), r * .7f, at, style = Stroke(line))
    }
}

@Composable
internal fun SignMark(sign: Sign, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    val ink = signColor(sign)
    val ground = ZloTheme.colors.surfaceCanvas
    Canvas(modifier.size(size)) { moon(sign, center, this.size.minDimension / 3.2f, ink, ground) }
}

private const val RING = 10
private const val NOTCH_DAYS = 14f

/**
 * A profile as a planet: its projects are the moons on the ring, and each project it settled
 * in the last two weeks is a notch further out, today's at the top and older ones clockwise.
 * What it shows is said in words beside it.
 */
@Composable
internal fun Planet(name: String, icon: ImageBitmap?, moons: List<Sign>, notches: List<Long>, now: Long, size: Dp = 84.dp) {
    val c = ZloTheme.colors
    val inks = moons.take(RING).map { signColor(it) }
    Box(Modifier.size(size).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val outer = this.size.minDimension / 2 - 2.dp.toPx()
            val ring = outer - 7.dp.toPx()
            drawCircle(c.borderStrong, ring, style = Stroke(1.dp.toPx()))
            notches.forEach { at ->
                val age = ((now - at) / 86_400_000f).coerceAtLeast(0f)
                if (age > NOTCH_DAYS) return@forEach
                val a = (-90f + age / NOTCH_DAYS * 360f) * PI.toFloat() / 180f
                val way = Offset(cos(a), sin(a))
                drawLine(c.textSecondary, center + way * (outer - 2.5.dp.toPx()), center + way * outer, 1.5.dp.toPx(), StrokeCap.Round)
            }
            moons.take(RING).forEachIndexed { i, sign ->
                val a = (-60f + i * 360f / moons.size.coerceIn(1, RING)) * PI.toFloat() / 180f
                moon(sign, center + Offset(cos(a), sin(a)) * ring, 4.5.dp.toPx(), inks[i], c.surfaceCanvas)
            }
        }
        ProfileAvatar(name, icon, size * .48f)
    }
}

/** "1 waits on you · 2 working", each in its own ink. */
@Composable
internal fun Standing(said: List<Said>, modifier: Modifier = Modifier) {
    val inks = said.map { signColor(it.sign) }
    val quiet = ZloTheme.colors.textSecondary
    Text(
        buildAnnotatedString {
            said.forEachIndexed { i, s ->
                if (i > 0) withStyle(SpanStyle(color = quiet)) { append(" · ") }
                withStyle(SpanStyle(color = inks[i])) { append(s.words) }
            }
        },
        modifier, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** Turning to Nova, and starting something: the two things done from anywhere in the garden. */
@Composable
internal fun NovaBar(startLabel: String, onNova: () -> Unit, onStart: () -> Unit, enabled: Boolean = true) {
    val c = ZloTheme.colors
    Column(Modifier.background(c.surfaceCanvas)) {
        HorizontalDivider(thickness = ZloTheme.hairline, color = c.hairline)
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.lg, vertical = Space.sm),
            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Pressable(Modifier.weight(1f), c.surfaceCard, enabled, onNova) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp), tint = c.textSecondary)
                Text("Ask Nova", maxLines = 1, style = MaterialTheme.typography.labelLarge, color = c.textPrimary)
            }
            Pressable(Modifier.weight(1f), c.textPrimary, enabled, onStart) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp), tint = c.surfaceCanvas)
                Text(startLabel, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge, color = c.surfaceCanvas)
            }
        }
    }
}

@Composable
private fun Pressable(modifier: Modifier, fill: Color, enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(Radius.field)
    Row(
        modifier.alpha(if (enabled) 1f else .4f).clip(shape).background(fill)
            .border(ZloTheme.hairline, ZloTheme.colors.borderStrong, shape)
            .clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm, Alignment.CenterHorizontally),
    ) { content() }
}

@Composable
internal fun Slip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = ZloTheme.colors
    Surface(onClick, modifier.heightIn(min = 48.dp), enabled, RoundedCornerShape(Radius.field), c.surfaceCard,
        border = androidx.compose.foundation.BorderStroke(ZloTheme.hairline, c.borderStrong)) {
        Box(Modifier.padding(horizontal = Space.md, vertical = Space.sm), contentAlignment = Alignment.CenterStart) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** What came with a result. Its files stay on the computer, so they are named here and not opened. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Brought(made: List<MadeFile>, changed: CodeChange?, modifier: Modifier = Modifier) {
    if (made.isEmpty() && changed == null) return
    val c = ZloTheme.colors
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        changed?.let { Text(changeWords(it), style = MaterialTheme.typography.labelMedium, color = c.textSecondary) }
        made.forEach { file ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Icon(Icons.Outlined.Description, "File on the computer", Modifier.size(14.dp), tint = c.textSecondary)
                Text(file.name, style = MaterialTheme.typography.labelMedium, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

internal fun changeWords(change: CodeChange): String {
    val files = if (change.files == 1) "1 file" else "${change.files} files"
    val note = if (change.undone) ", taken back" else if (change.mixed) ", some by other work" else ""
    return "$files  +${change.added} −${change.removed}$note"
}

/**
 * The garden's own states around [content]: not read yet, not reachable, or shown as it was
 * kept while the computer has not answered.
 */
@Composable
internal fun MissionFrame(ui: MissionUi, failed: Boolean, onRetry: () -> Unit, onOpenThreads: () -> Unit, content: @Composable () -> Unit) {
    val lost = ui.error ?: "Check that it is awake and on your tailnet.".takeIf { failed }
    when {
        ui.map != null -> Column {
            if (!ui.fresh) {
                ZloNotice(if (lost != null) "The computer can't be reached. This is how it stood last." else "Catching up with the computer…",
                    Modifier.padding(horizontal = Space.gutter, vertical = Space.xs), error = lost != null)
            } else if (failed) RefreshError(onRetry)
            content()
        }
        lost != null -> Column {
            ZloEmptyState("The garden can't be reached", lost, Modifier.weight(1f), "Try again", onRetry)
            Box(Modifier.fillMaxWidth().padding(bottom = Space.xl), contentAlignment = Alignment.Center) {
                com.zlo.mobile.core.ui.components.ZloTextButton("Open the conversations kept on this phone", onOpenThreads)
            }
        }
        else -> SkeletonList()
    }
}
