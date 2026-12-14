package com.zlo.mobile.core.ui.components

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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

private fun modelName(id: String): String {
    if (!id.startsWith("claude-") && !id.startsWith("gpt-") && !id.startsWith("gemini-")) return id
    val name = if (id.startsWith("claude-")) {
        id.removePrefix("claude-").replace(Regex("([a-z]+)-(\\d+)-(\\d+)$"), "$1-$2.$3")
    } else id
    return name.split('-').joinToString(" ") {
        if (it == "gpt") "GPT" else it.replaceFirstChar { ch -> ch.uppercase() }
    }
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
    Box(modifier.heightIn(min = 48.dp).clickable(enabled, "Change model and thinking", Role.Button, onClick),
        contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier.border(ZloTheme.stroke, c.borderStrong, CircleShape)
                .padding(start = Space.md, end = Space.sm, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (providerId != null) ProviderMark(providerId, Modifier.semantics { contentDescription = providerId }, 17.dp)
            Text(model?.let(::modelName) ?: providerId ?: "Profile default", Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("· ${thinkingLabel(effort)}", color = c.textSecondary, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(16.dp), tint = c.textSecondary)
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
                Text("Model", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                if (onReset != null) ZloTextButton("Use profile default", onReset)
                IconButton(onDismiss) { Icon(Icons.Outlined.Close, "Close picker", tint = c.textSecondary) }
            }
            if (searchable) {
                ZloTextField(search, { search = it }, "Search models or providers", Modifier.padding(vertical = Space.sm),
                    leading = { Icon(Icons.Outlined.Search, null) },
                    trailing = {
                        if (search.isNotEmpty()) {
                            IconButton({ search = "" }) { Icon(Icons.Outlined.Close, "Clear search") }
                        }
                    },
                )
            }
            val groups = remember(providers, query) {
                providers.mapNotNull { provider ->
                    val matches = provider.models.ifEmpty { listOf<String?>(null) }.filter {
                        provider.name.contains(query, true) || provider.provider.contains(query, true) ||
                            (it != null && (it.contains(query, true) || modelName(it).contains(query, true)))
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
                            Text(provider.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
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
                            Text(model?.let(::modelName) ?: "Provider default", Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp))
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

@OptIn(ExperimentalMaterial3Api::class)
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
        Text("Thinking", style = MaterialTheme.typography.titleMedium)
        Text(thinkingLabel(effort), style = MaterialTheme.typography.titleSmall, color = c.textSecondary)
    }
    // Let Slider own gestures, accessibility actions and keyboard control. Its thumb
    // reserves the same inset as the canvas so end stops remain fully visible.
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
        Slider(
            value = index.toFloat(), valueRange = 0f..levels.size.toFloat(), steps = levels.size - 1,
            onValueChange = { value ->
                val next = value.roundToInt()
                if (next != lastTick) {
                    lastTick = next
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onChange(stops[next])
                }
            },
            modifier = Modifier.fillMaxWidth().height(64.dp).semantics {
                contentDescription = "Thinking"
                stateDescription = thinkingLabel(effort)
            },
            thumb = { Spacer(Modifier.size(Space.xl)) }, track = { Spacer(Modifier.fillMaxSize()) },
        )
    }
}
