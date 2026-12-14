package com.zlo.mobile.feature.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.ConnectionStatus
import com.zlo.mobile.core.ui.theme.ZloTheme
import java.time.Duration
import java.time.Instant

@Composable
internal fun ZloCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ZloTheme.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(0.5.dp, colors.hairline, RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceCard,
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = ZloTheme.colors.textTertiary,
        modifier = modifier,
    )
}

@Composable
internal fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(
        modifier = modifier
            .size(size)
            .background(color, CircleShape),
    )
}

@Composable
internal fun MonoText(text: String, modifier: Modifier = Modifier, color: Color = ZloTheme.colors.textSecondary) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = color,
        modifier = modifier,
    )
}

@Composable
internal fun ErrorCard(
    error: ConnectErrorUi,
    onDismiss: () -> Unit,
    onAllowInsecure: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = ZloTheme.colors
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(0.5.dp, colors.statusFailed.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        color = colors.statusFailedBg,
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = colors.statusFailed, modifier = Modifier.size(20.dp))
                Text(error.title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
            }
            Text(error.message, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
            error.hint?.let { MonoText(it, color = colors.textTertiary) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                val host = error.insecureHost
                if (host != null && onAllowInsecure != null) {
                    TextButton(onClick = { onAllowInsecure(host) }) {
                        Text("Allow HTTP to $host", color = colors.statusNeedsInput)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

internal fun statusColorFor(status: ConnectionStatus?, isActive: Boolean, colors: com.zlo.mobile.core.ui.theme.ZloSemanticColors): Color =
    if (!isActive || status == null) {
        colors.textTertiary
    } else {
        when (status) {
            is ConnectionStatus.Live -> colors.statusDone
            is ConnectionStatus.Connecting, is ConnectionStatus.Reconnecting -> colors.statusNeedsInput
            is ConnectionStatus.AuthError, is ConnectionStatus.Error -> colors.statusFailed
            ConnectionStatus.Disconnected -> colors.textTertiary
        }
    }

internal fun statusLabelFor(status: ConnectionStatus?): String = when (status) {
    is ConnectionStatus.Live -> "Live"
    is ConnectionStatus.Connecting -> "Connecting…"
    is ConnectionStatus.Reconnecting -> "Reconnecting in ${status.delaySeconds}s"
    is ConnectionStatus.AuthError -> "Re-pair needed"
    is ConnectionStatus.Error -> "Unreachable"
    ConnectionStatus.Disconnected, null -> "Offline"
}

/** `2026-12-14T12:15:00Z` → "5m ago" (best effort; falls back to the raw text). */
internal fun relativeIso(iso: String?, now: Instant = Instant.now()): String? {
    if (iso.isNullOrBlank()) return null
    val then = runCatching { Instant.parse(iso) }.getOrNull() ?: return iso
    val secs = Duration.between(then, now).seconds
    return when {
        secs < 0 -> "in ${formatSpan(-secs)}"
        secs < 45 -> "just now"
        else -> "${formatSpan(secs)} ago"
    }
}

private fun formatSpan(secs: Long): String = when {
    secs < 60 -> "${secs}s"
    secs < 3_600 -> "${secs / 60}m"
    secs < 86_400 -> "${secs / 3_600}h"
    else -> "${secs / 86_400}d"
}
