package com.zlo.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.ui.components.ZloSecondaryButton
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.mission.NovaCue
import java.util.UUID

/** What Nova proposes or points to, over whichever screen the person is on. It never moves them by itself. */
@Composable
internal fun NovaBanner(
    cue: NovaCue,
    directiveId: Long,
    onStart: (NovaCue.Start, actionId: String, done: () -> Unit) -> Unit,
    onGo: (NovaCue.Way) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZloTheme.colors
    val shape = RoundedCornerShape(Radius.card)
    // Pressed again after a lost answer, it is the same start.
    val actionId = rememberSaveable(directiveId) { "mobile-${UUID.randomUUID()}" }
    var starting by remember(directiveId) { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm)
            .background(c.surfaceElevated, shape).border(ZloTheme.hairline, c.borderStrong, shape)
            .padding(start = Space.lg, end = Space.xs, top = Space.xs, bottom = Space.xs)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Outlined.AutoAwesome, "Nova", Modifier.padding(top = 14.dp).size(18.dp), tint = c.textSecondary)
        Column(Modifier.weight(1f).padding(start = Space.md, end = Space.sm, top = Space.sm, bottom = Space.sm)) {
            when (cue) {
                is NovaCue.Start -> {
                    Text("Nova would like to start this in ${cue.profileName}", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    Text(cue.prompt, Modifier.padding(vertical = Space.xs).heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    if (cue.elsewhere) Text("It is for another computer. Start it in ZLO there.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        // Neither answer stands out: it starts on the person's word alone.
                        if (!cue.elsewhere) ZloSecondaryButton("Start", {
                            starting = true
                            onStart(cue, actionId) { starting = false }
                        }, enabled = !starting)
                        ZloSecondaryButton("Not now", onDismiss, enabled = !starting)
                    }
                }
                is NovaCue.Go -> ZloTextButton(cue.label, { onGo(cue.to) })
                is NovaCue.Note -> Text(cue.text, Modifier.padding(vertical = Space.sm), style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
            }
        }
        if (cue !is NovaCue.Start) IconButton(onDismiss) {
            Icon(Icons.Rounded.Close, "Dismiss", Modifier.size(18.dp), tint = c.textSecondary)
        }
    }
}
