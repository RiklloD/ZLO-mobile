package com.zlo.mobile.feature.inspector

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.ZloError
import com.zlo.mobile.core.ui.components.ZloSkeletonLine
import com.zlo.mobile.core.ui.theme.ZloTheme

@Composable
internal fun LoadingRows() {
    Column(Modifier.padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        repeat(3) {
            ZloSkeletonLine(Modifier.fillMaxWidth(.68f))
            ZloSkeletonLine(Modifier.fillMaxWidth(.4f).padding(bottom = 16.dp))
        }
    }
}

@Composable
internal fun InlineError(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val colors = ZloTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceCard)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = colors.statusFailed,
        )
        if (onRetry != null) {
            TextButton(onClick = onRetry) { Text("Retry") }
        }
    }
}

@Composable
internal fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            ) {
                Text(
                    confirmLabel,
                    color = if (destructive) ZloTheme.colors.statusFailed else MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

internal fun Throwable.userMessage(): String = when (this) {
    is ZloError -> message
    else -> message?.takeIf { it.isNotBlank() } ?: "Something went wrong."
}

/** Backend timestamps may arrive in seconds or milliseconds; normalise to epoch millis. */
internal fun Long.asEpochMillis(): Long = if (this in 1 until 100_000_000_000L) this * 1000L else this

internal fun formatSeconds(totalSeconds: Long): String {
    val sec = totalSeconds.coerceAtLeast(0L)
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}
