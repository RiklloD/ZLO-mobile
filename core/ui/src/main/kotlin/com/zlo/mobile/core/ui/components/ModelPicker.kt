package com.zlo.mobile.core.ui.components

import com.zlo.mobile.core.ui.kit.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.ProviderInfo
import com.zlo.mobile.core.ui.theme.*
import kotlin.math.roundToInt

private fun thinkingLabel(level: String?) = when (level) {
    null -> "Auto"
    "xhigh" -> "Extra high"
    else -> level.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

@Composable
fun ModelPill(
    providerId: String?,
    model: String?,
    effort: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = ZloTheme.colors
    Box(modifier.heightIn(min = 48.dp).clickable(enabled, "Change model and thinking", Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier.background(c.surfaceElevated, CircleShape)
                .padding(start = Space.md, end = Space.sm, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // The computer's own engine is ZLO, and wears no mark in ZLO.
            val own = providerId == "ironclaw"
            if (providerId != null && !own) ProviderMark(providerId, Modifier.semantics { contentDescription = providerId }, 17.dp)
            Text(model?.takeIf { it != "ironclaw" }?.let(::shortModelLabel) ?: (if (own) "ZLO" else providerId) ?: "Profile default", Modifier.widthIn(max = 170.dp),
                style = ZloTheme.type.labelLarge, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("· ${thinkingLabel(effort)}", color = c.textSecondary, style = ZloTheme.type.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Glyph.ChevronDown, null, Modifier.size(16.dp), tint = c.textSecondary)
        }
    }
}

private data class Choice(val provider: String?, val model: String?, val effort: String?)

@Composable
fun ModelPickerSheet(
    providers: List<ProviderInfo>,
    currentProvider: String?,
    currentModel: String?,
    currentEffort: String?,
    onApply: (String, String?, String?) -> Unit,
    onDismiss: () -> Unit,
    busy: Boolean = false,
    loading: Boolean = false,
    onReset: (() -> Unit)? = null,
) {
    var draft by remember { mutableStateOf<Choice?>(null) }
    val choice = draft ?: Choice(currentProvider, currentModel, currentEffort)
    val active = providers.firstOrNull { it.provider == choice.provider }
    val valid = active != null && (choice.model in active.models || (active.models.isEmpty() && choice.model == null))
    val levels = active?.effortsForModel(choice.model).orEmpty().distinct()
    val effort = choice.effort?.takeIf { it in levels }
    var search by remember { mutableStateOf("") }
    val query = search.trim()
    val c = ZloTheme.colors
    ZloSheet(onDismiss) {
        val focus = LocalFocusManager.current
        val searchable = providers.sumOf { maxOf(1, it.models.size) } > 6 || query.isNotEmpty()
        Column(Modifier.fillMaxWidth().heightIn(max = 734.dp).padding(horizontal = Space.gutter)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Model", Modifier.weight(1f), style = ZloTheme.type.titleLarge)
                if (onReset != null) ZloTextButton("Use profile default", onReset)
                IconButton(onDismiss) { Icon(Glyph.Close, "Close picker", tint = c.textSecondary) }
            }
            if (searchable) {
                ZloTextField(search, { search = it }, "Search models or providers", Modifier.padding(vertical = Space.sm),
                    leading = { Icon(Glyph.Search, null) },
                    trailing = {
                        if (search.isNotEmpty()) {
                            IconButton({ search = "" }) { Icon(Glyph.Close, "Clear search") }
                        }
                    },
                )
            }
            val groups = remember(providers, query) {
                providers.mapNotNull { provider ->
                    val matches = provider.models.ifEmpty { listOf<String?>(null) }.filter {
                        provider.name.contains(query, true) || provider.provider.contains(query, true) ||
                            (it != null && (it.contains(query, true) || shortModelLabel(it).contains(query, true)))
                    }
                    if (matches.isEmpty()) null else provider to matches
                }
            }
            val list = rememberLazyListState()
            LaunchedEffect(query, providers, currentProvider, currentModel) {
                // Keep the selected row in view on open and return to the top when filtering.
                val before = groups.takeWhile { it.first.provider != currentProvider }
                val row = groups.getOrNull(before.size)?.second?.indexOf(currentModel) ?: -1
                val start = if (query.isEmpty() && row >= 0) {
                    before.sumOf { it.second.size + 1 } + (row - 1).coerceAtLeast(0)
                } else 0
                list.scrollToItem(start)
            }
            LazyColumn(Modifier.weight(1f, fill = searchable).fillMaxWidth(), state = list,
                contentPadding = PaddingValues(bottom = Space.md)) {
                if (groups.isEmpty()) item {
                    Text(when {
                        loading -> "Loading models…"
                        providers.isEmpty() -> "No models available on this host."
                        else -> "No matching models"
                    }, Modifier.padding(vertical = Space.xl), color = c.textSecondary)
                }
                groups.forEach { (provider, models) ->
                    item {
                        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                            ProviderMark(provider.provider)
                            Text(provider.name, Modifier.semantics { heading() }, style = ZloTheme.type.titleSmall,
                                color = c.textSecondary)
                        }
                    }
                    items(models) { model ->
                        val selected = provider.provider == choice.provider && model == choice.model
                        Row(
                            Modifier.fillMaxWidth().background(if (selected) c.surfaceElevated else Color.Transparent,
                                RoundedCornerShape(Radius.field)).selectable(selected, role = Role.RadioButton) {
                                focus.clearFocus()
                                draft = Choice(provider.provider, model, effort?.takeIf { it in provider.effortsForModel(model) })
                            }.heightIn(min = 48.dp).padding(start = Space.xxl, end = Space.md, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(model?.let(::shortModelLabel) ?: "Provider default", Modifier.weight(1f),
                                style = ZloTheme.type.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (selected) Icon(Glyph.Check, null, Modifier.size(20.dp))
                        }
                    }
                }
            }
            HorizontalDivider(thickness = ZloTheme.hairline, color = c.borderStrong)
            if (valid && levels.isNotEmpty()) {
                ThinkingField(levels, effort) { draft = choice.copy(effort = it) }
            }
            ZloPrimaryButton("Apply", { active?.let { onApply(it.provider, choice.model, effort) } },
                Modifier.fillMaxWidth().padding(vertical = Space.lg), enabled = valid && !busy)
        }
    }
}

private val bayer = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

@Composable
private fun ThinkingField(levels: List<String>, effort: String?, onChange: (String?) -> Unit) {
    val c = ZloTheme.colors
    val haptic = LocalHapticFeedback.current
    val stops = listOf(null) + levels
    val index = stops.indexOf(effort)
    var lastTick by remember(levels, index) { mutableIntStateOf(index) }
    val fraction by animateFloatAsState(index.toFloat() / levels.size, tween(100), label = "Thinking cursor")
    Row(Modifier.fillMaxWidth().padding(top = Space.lg, bottom = Space.sm),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Thinking", style = ZloTheme.type.titleMedium)
        Text(thinkingLabel(effort), style = ZloTheme.type.titleSmall, color = c.textSecondary)
    }
    Box(Modifier.fillMaxWidth().background(c.surfaceCard, RoundedCornerShape(Radius.field))
        .border(ZloTheme.hairline, c.borderStrong, RoundedCornerShape(Radius.field))) {
        Canvas(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = Space.md)) {
            val columns = (size.width / 5.dp.toPx()).roundToInt().coerceAtLeast(2)
            fun x(t: Float) = size.width * if (layoutDirection == LayoutDirection.Rtl) 1f - t else t
            val center = size.height / 2
            for (col in 0..columns) {
                val t = col.toFloat() / columns
                for (row in 0..6) {
                    val lit = t <= fraction && bayer[row % 4 * 4 + col % 4] < fraction * 16
                    drawCircle(if (lit) c.textPrimary else c.textPrimary.copy(alpha = .16f),
                        1.dp.toPx(), Offset(x(t), center + (row - 3) * 5.dp.toPx()))
                }
            }
            for (stop in stops.indices) {
                val pos = x(stop.toFloat() / levels.size)
                drawLine(c.textSecondary, Offset(pos, center + 22.dp.toPx()), Offset(pos, center + 26.dp.toPx()), 1.dp.toPx())
            }
            val cursor = x(fraction)
            drawLine(c.textPrimary, Offset(cursor, center - 22.dp.toPx()), Offset(cursor, center + 20.dp.toPx()), 1.5.dp.toPx())
        }
        // The field under the finger, and a slider to a screen reader.
        fun at(x: Float, width: Int, inset: Float, rtl: Boolean): Int {
            val t = ((x - inset) / (width - 2 * inset)).coerceIn(0f, 1f)
            return ((if (rtl) 1f - t else t) * levels.size).roundToInt()
        }
        fun pick(next: Int) {
            if (next == lastTick) return
            lastTick = next
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onChange(stops[next])
        }
        // A lambda, not `::pick`: two references to one local function count as equal, and the first would stay.
        val choose by rememberUpdatedState<(Int) -> Unit> { pick(it) }
        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
        Spacer(
            Modifier.fillMaxWidth().height(64.dp)
                .semantics {
                    contentDescription = "Thinking"
                    stateDescription = thinkingLabel(effort)
                    progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..levels.size.toFloat(), levels.size - 1)
                    setProgress { pick(it.roundToInt().coerceIn(stops.indices)); true }
                }
                .pointerInput(levels) {
                    awaitEachGesture {
                        val inset = Space.md.toPx()
                        val down = awaitFirstDown()
                        choose(at(down.position.x, size.width, inset, rtl))
                        down.consume()
                        horizontalDrag(down.id) {
                            choose(at(it.position.x, size.width, inset, rtl))
                            it.consume()
                        }
                    }
                },
        )
    }
}
