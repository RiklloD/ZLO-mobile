package com.zlo.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.ThreadMoveState
import com.zlo.mobile.core.ui.theme.ZloTheme

/**
 * A "Continue on <computer>" send, shown over whichever screen the person is on: the
 * send in flight, or why it failed with "Try again". An arrived thread opens instead.
 */
@Composable
internal fun ThreadMoveBanner(
    move: ThreadMoveState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZloTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val title = "“${if (move.title.length > 40) move.title.take(39).trimEnd() + "…" else move.title}”"
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .background(c.surfaceElevated, shape)
            .border(ZloTheme.hairline, c.borderStrong, shape)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (move) {
            is ThreadMoveState.Failed -> {
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    Text(
                        "Couldn't send $title to ${move.toLabel}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(move.why, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
                TextButton(onClick = onRetry) { Text("Try again", color = c.textPrimary) }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Dismiss", tint = c.textSecondary, modifier = Modifier.size(18.dp))
                }
            }
            else -> {
                CircularProgressIndicator(Modifier.size(16.dp), color = c.textSecondary, strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Sending $title to ${move.toLabel}…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(vertical = 14.dp, horizontal = 0.dp).padding(end = 12.dp),
                )
            }
        }
    }
}
