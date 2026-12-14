package com.zlo.mobile.feature.connect

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.ConnectionStatus
import java.time.Duration
import java.time.Instant

@Composable
internal fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(
        modifier = modifier
            .size(size)
            .background(color, CircleShape),
    )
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
    is ConnectionStatus.Live -> "Connected"
    is ConnectionStatus.Connecting -> "Connecting…"
    is ConnectionStatus.Reconnecting -> "Reconnecting"
    is ConnectionStatus.AuthError -> "Pair again"
    is ConnectionStatus.Error -> "Can’t reach"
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
