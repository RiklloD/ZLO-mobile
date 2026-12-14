package com.zlo.mobile.feature.thread.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.AgentRequestItem
import com.zlo.mobile.core.model.GateResolution
import com.zlo.mobile.core.model.GatePromptView
import com.zlo.mobile.core.model.GoalCheckStatus
import com.zlo.mobile.core.model.GoalRecord
import com.zlo.mobile.core.ui.theme.ZloTheme

/** Pinned under the top bar whenever the agent is waiting on the person. */
@Composable
internal fun AttentionStrip(
    gate: GatePromptView?,
    requests: List<AgentRequestItem>,
    goal: GoalRecord?,
    busyActions: Set<String>,
    onResolveGate: (GatePromptView, GateResolution, Boolean, String?) -> Unit,
    onAnswerRequest: (AgentRequestItem, String?, Boolean) -> Unit,
    onRunCheck: () -> Unit,
    onStopRetrying: () -> Unit,
) {
    if (gate == null && requests.isEmpty() && goal == null) return
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gate?.let { GateCard(it, busy = "gate" in busyActions, onResolve = onResolveGate) }
        requests.forEach { req ->
            AgentRequestCard(req, busy = "request:${req.id}" in busyActions, onAnswer = onAnswerRequest)
        }
        goal?.let { GoalStrip(it, busy = "goal" in busyActions, onRunCheck = onRunCheck, onStopRetrying = onStopRetrying) }
    }
}

@Composable
private fun AttentionCard(
    accent: Color,
    accentBg: Color,
    icon: ImageVector,
    eyebrow: String,
    trailing: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = ZloTheme.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(accentBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, tint = accent, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(eyebrow, style = MaterialTheme.typography.labelMedium, color = accent)
                }
                Spacer(Modifier.weight(1f))
                trailing?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            content()
        }
    }
}

// ------------------------------------------------------------------ gate

@Composable
private fun GateCard(
    gate: GatePromptView,
    busy: Boolean,
    onResolve: (GatePromptView, GateResolution, Boolean, String?) -> Unit,
) {
    val colors = ZloTheme.colors
    var declining by remember(gate.gateRef) { mutableStateOf(false) }
    AttentionCard(
        accent = colors.statusNeedsInput,
        accentBg = colors.statusNeedsInputBg,
        icon = Icons.Outlined.Shield,
        eyebrow = "Approval needed",
        trailing = gate.capabilityId,
    ) {
        Text(gate.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
        gate.summary?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, maxLines = 8, overflow = TextOverflow.Ellipsis)
        }
        if (gate.details.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.codeBg)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                gate.details.forEach { d ->
                    Row {
                        Text(
                            d.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textTertiary,
                            modifier = Modifier.width(84.dp),
                            maxLines = 2,
                        )
                        Text(
                            d.value,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.textPrimary,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { declining = true }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Decline") }
            if (gate.allowAlways) {
                FilledTonalButton(
                    onClick = { onResolve(gate, GateResolution.APPROVED, true, null) },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { Text("Always") }
            }
            Button(
                onClick = { onResolve(gate, GateResolution.APPROVED, false, null) },
                enabled = !busy,
                modifier = Modifier.weight(1f),
            ) { Text("Approve") }
        }
    }
    if (declining) {
        var feedback by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { declining = false },
            title = { Text("Decline ${gate.capabilityId ?: "this action"}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Optionally tell the agent what to do instead.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                    OutlinedTextField(
                        value = feedback,
                        onValueChange = { feedback = it },
                        placeholder = { Text("Feedback (optional)") },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    declining = false
                    onResolve(gate, GateResolution.DECLINED, false, feedback.trim().ifEmpty { null })
                }) { Text("Decline", color = colors.statusFailed) }
            },
            dismissButton = { TextButton(onClick = { declining = false }) { Text("Cancel") } },
        )
    }
}

// ------------------------------------------------------------------ agent request

@Composable
private fun AgentRequestCard(
    request: AgentRequestItem,
    busy: Boolean,
    onAnswer: (AgentRequestItem, String?, Boolean) -> Unit,
) {
    val colors = ZloTheme.colors
    val isSecret = request.kind.equals("secret", ignoreCase = true)
    AttentionCard(
        accent = colors.statusNeedsInput,
        accentBg = colors.statusNeedsInputBg,
        icon = if (isSecret) Icons.Outlined.Key else Icons.Outlined.Link,
        eyebrow = if (isSecret) "Secret requested" else "Machine link requested",
    ) {
        Text(
            request.title ?: if (isSecret) "The agent needs a secret" else "The agent wants to link a machine",
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        request.prompt?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        if (isSecret) {
            // Plain `remember` (not saveable): the secret never lands in the saved-state bundle.
            var value by remember(request.id) { mutableStateOf("") }
            var reveal by remember(request.id) { mutableStateOf(false) }
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(request.label ?: "Secret") },
                placeholder = request.hint?.let { { Text(it) } },
                singleLine = true,
                visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                trailingIcon = {
                    IconButton(onClick = { reveal = !reveal }) {
                        Icon(
                            if (reveal) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (reveal) "Hide" else "Show",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { onAnswer(request, null, false) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text("Decline")
                }
                Button(
                    onClick = {
                        val secret = value
                        value = ""
                        onAnswer(request, secret, true)
                    },
                    enabled = !busy && value.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text("Submit") }
            }
        } else {
            val targetEnvId = request.environmentId?.takeIf { it.isNotBlank() }
            request.hint?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary)
            }
            if (targetEnvId == null) {
                Text(
                    "No target machine is linked yet. Pair the machine in ZLO first or decline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { onAnswer(request, null, false) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text("Decline")
                }
                if (targetEnvId != null) {
                    Button(
                        onClick = { onAnswer(request, targetEnvId, true) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Approve")
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ goal

@Composable
private fun GoalStrip(goal: GoalRecord, busy: Boolean, onRunCheck: () -> Unit, onStopRetrying: () -> Unit) {
    val colors = ZloTheme.colors
    val check = goal.check
    var expanded by remember { mutableStateOf(false) }
    val status = check?.status
    val (label, fg, bg) = when (status) {
        GoalCheckStatus.AWAITING_APPROVAL -> Triple("Awaiting approval", colors.statusNeedsInput, colors.statusNeedsInputBg)
        GoalCheckStatus.RUNNING, GoalCheckStatus.PENDING -> Triple("Running", colors.statusWorking, colors.statusWorkingBg)
        GoalCheckStatus.PASSED -> Triple("Passed", colors.statusDone, colors.statusDoneBg)
        GoalCheckStatus.FAILED -> Triple("Failed", colors.statusFailed, colors.statusFailedBg)
        GoalCheckStatus.NEEDS_YOU -> Triple("Needs you", colors.statusNeedsInput, colors.statusNeedsInputBg)
        GoalCheckStatus.STOPPED -> Triple("Stopped", colors.textSecondary, colors.surfaceElevated)
        GoalCheckStatus.NOT_RUN -> Triple("Not run", colors.textSecondary, colors.surfaceElevated)
        GoalCheckStatus.UNKNOWN, null -> Triple("Goal", colors.textSecondary, colors.surfaceElevated)
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, colors.hairline, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable { expanded = !expanded },
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Flag, null, tint = colors.statusPinned, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    goal.objective,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                    maxLines = if (expanded) 6 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (check != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        color = fg,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            if (check != null && expanded) {
                Text(
                    "$ ${check.command}" + if (check.attempts > 0) "  ·  attempt ${check.attempts}/${check.maxAttempts}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                check.outputTail?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it.takeLast(800),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textTertiary,
                        maxLines = 10,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.codeBg)
                            .padding(8.dp),
                    )
                }
            }
            val canRun = status == GoalCheckStatus.AWAITING_APPROVAL || status == GoalCheckStatus.FAILED ||
                status == GoalCheckStatus.NEEDS_YOU || status == GoalCheckStatus.STOPPED || status == GoalCheckStatus.NOT_RUN
            val canStop = status == GoalCheckStatus.RUNNING || status == GoalCheckStatus.PENDING ||
                status == GoalCheckStatus.FAILED || status == GoalCheckStatus.NEEDS_YOU
            if (check != null && (canRun || canStop)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canStop) {
                        OutlinedButton(onClick = onStopRetrying, enabled = !busy) { Text("Stop retrying") }
                    }
                    if (canRun) {
                        FilledTonalButton(onClick = onRunCheck, enabled = !busy) { Text("Run check") }
                    }
                }
            }
        }
    }
}
