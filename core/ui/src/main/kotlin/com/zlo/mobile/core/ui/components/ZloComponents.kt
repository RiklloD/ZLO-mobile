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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zlo.mobile.core.model.InboxStatus
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlin.math.abs

@Composable
fun StatusPill(
    status: InboxStatus,
    modifier: Modifier = Modifier,
    elapsedLabel: String? = null,
) {
    val colors = ZloTheme.colors
    val (label, fg, bg) = when (status) {
        InboxStatus.NEEDS_INPUT -> Triple("Needs you", colors.statusNeedsInput, colors.statusNeedsInputBg)
        InboxStatus.WORKING -> Triple(
            if (elapsedLabel != null) "Running · $elapsedLabel" else "Running",
            colors.statusWorking,
            colors.statusWorkingBg,
        )
        InboxStatus.BACKGROUND -> Triple("Subagents", colors.statusWorking, colors.statusWorkingBg)
        InboxStatus.DONE -> Triple("Done", colors.statusDone, colors.statusDoneBg)
        InboxStatus.WOKE -> Triple("Woke", colors.statusDone, colors.statusDoneBg)
        InboxStatus.FAILED -> Triple("Failed", colors.statusFailed, colors.statusFailedBg)
        InboxStatus.INTERRUPTED -> Triple("Interrupted", colors.statusFailed, colors.statusFailedBg)
        InboxStatus.LIMITED -> Triple("Limit hit", colors.statusLimited, colors.statusLimitedBg)
        InboxStatus.STOPPED -> Triple("Stopped", colors.textSecondary, colors.surfaceElevated)
        InboxStatus.UNKNOWN -> Triple("Active", colors.textSecondary, colors.surfaceElevated)
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(fg),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
    val palette = listOf(
        Color(0xFF4F46E5),
        Color(0xFF0891B2),
        Color(0xFF059669),
        Color(0xFFD97706),
        Color(0xFF9333EA),
        Color(0xFFE11D48),
    )
    val tint = palette[abs(name.hashCode()) % palette.size]
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.18f))
            .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials,
            color = tint,
            fontSize = (size.value * 0.38f).sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.SansSerif,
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
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

fun shortModelLabel(raw: String): String {
    val cleaned = raw.trim()
    return when {
        cleaned.startsWith("claude-") -> cleaned.removePrefix("claude-").replace("-", " ")
        cleaned.startsWith("gemini-") -> cleaned.removePrefix("gemini-").replace("-", " ")
        cleaned.startsWith("gpt-") -> cleaned.uppercase().replace("-", " ")
        else -> cleaned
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
