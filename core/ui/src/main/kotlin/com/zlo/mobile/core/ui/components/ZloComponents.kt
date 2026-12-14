package com.zlo.mobile.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zlo.mobile.core.model.InboxStatus
import com.zlo.mobile.core.ui.theme.Geist
import com.zlo.mobile.core.ui.theme.ZloTheme

@Composable
fun StatusPill(
    status: InboxStatus,
    modifier: Modifier = Modifier,
    elapsedLabel: String? = null,
) {
    val c = ZloTheme.colors
    val (label, color, icon) = when (status) {
        InboxStatus.NEEDS_INPUT -> Triple("Needs you", c.statusNeedsInput, Icons.Outlined.PanTool)
        InboxStatus.WORKING -> Triple("Working", c.statusWorking, Icons.Outlined.Timelapse)
        InboxStatus.BACKGROUND -> Triple("Subagents", c.statusWorking, Icons.Outlined.AccountTree)
        InboxStatus.DONE -> Triple("Done", c.success, Icons.Outlined.CheckCircle)
        InboxStatus.WOKE -> Triple("Woke", c.success, Icons.Outlined.Alarm)
        InboxStatus.FAILED -> Triple("Failed", c.danger, Icons.Outlined.ErrorOutline)
        InboxStatus.INTERRUPTED -> Triple("Interrupted", c.danger, Icons.Outlined.PauseCircleOutline)
        InboxStatus.LIMITED -> Triple("Limit hit", c.warning, Icons.Outlined.Speed)
        InboxStatus.STOPPED -> Triple("Stopped", c.textSecondary, Icons.Outlined.StopCircle)
        InboxStatus.UNKNOWN -> Triple("Active", c.textSecondary, Icons.Outlined.MoreHoriz)
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, Modifier.size(15.dp), tint = color)
        Text(
            if (status == InboxStatus.WORKING && elapsedLabel != null) "$label · $elapsedLabel" else label,
            color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

// Snoozing is an inbox state, independent of the run status.
@Composable
fun SnoozedMark(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Outlined.Snooze, null, Modifier.size(15.dp), tint = ZloTheme.colors.textSecondary)
        Text("Snoozed", color = ZloTheme.colors.textSecondary, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun EngineBadge(
    label: String,
    modifier: Modifier = Modifier,
    monospace: Boolean = false,
) {
    val colors = ZloTheme.colors
    Surface(
        modifier = modifier.border(0.5.dp, colors.hairline, RoundedCornerShape(6.dp)),
        shape = RoundedCornerShape(6.dp),
        color = colors.surfaceElevated,
    ) {
        Text(
            text = shortModelLabel(label),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = if (monospace) {
                MaterialTheme.typography.labelSmall
            } else {
                MaterialTheme.typography.labelMedium
            },
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ProfileMonogram(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    val initials = name
        .trim()
        .split(Regex("[\\s_-]+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "Z" }
    val palette = if (ZloTheme.colors.dark) {
        listOf(0xFFAFA5FF, 0xFF6DD9F3, 0xFF72DEB1, 0xFFFFC576, 0xFFD4A0FF, 0xFFFF92AB)
    } else {
        listOf(0xFF5044A1, 0xFF00657D, 0xFF046347, 0xFF874900, 0xFF773699, 0xFFA02343)
    }
    val tint = Color(palette[name.hashCode().mod(palette.size)])
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(28))
            .background(tint.copy(alpha = 0.12f))
            .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(28)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials,
            color = tint,
            fontSize = (size.value * 0.38f).sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = Geist,
        )
    }
}

@Composable
fun ZloEmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = ZloTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            ZloPrimaryButton(actionLabel, onAction)
        }
    }
}

/** A model id as people read it: `claude-opus-5-5` → "Opus 5.5", `gpt-6.3-astra` → "GPT 6.3 Astra". */
fun shortModelLabel(raw: String): String {
    val id = raw.trim()
    if (!id.startsWith("claude-") && !id.startsWith("gpt-") && !id.startsWith("gemini-")) return id
    val name = if (id.startsWith("claude-")) {
        id.removePrefix("claude-").replace(Regex("([a-z]+)-(\\d+)-(\\d+)$"), "$1-$2.$3")
    } else {
        id
    }
    return name.split('-').joinToString(" ") {
        if (it == "gpt") "GPT" else it.replaceFirstChar { ch -> ch.uppercase() }
    }
}

fun formatRelativeTime(epochMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    if (epochMillis <= 0L) return ""
    val diffSec = ((nowMillis - epochMillis) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 45 -> "now"
        diffSec < 3600 -> "${diffSec / 60}m"
        diffSec < 86_400 -> "${diffSec / 3600}h"
        diffSec < 7 * 86_400 -> "${diffSec / 86_400}d"
        else -> "${diffSec / (7 * 86_400)}w"
    }
}

fun formatElapsedDuration(startedAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val sec = ((nowMillis - startedAtMillis) / 1000L).coerceAtLeast(0L)
    val min = sec / 60L
    val remSec = sec % 60L
    val hr = min / 60L
    val remMin = min % 60L
    return when {
        hr > 0 -> "${hr}h ${remMin}m"
        min > 0 -> "${min}m ${remSec}s"
        else -> "${remSec}s"
    }
}
