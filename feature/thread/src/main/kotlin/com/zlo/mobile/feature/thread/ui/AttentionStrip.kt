package com.zlo.mobile.feature.thread.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.AgentRequestItem
import com.zlo.mobile.core.model.GatePromptView
import com.zlo.mobile.core.model.GateResolution
import com.zlo.mobile.core.model.GoalCheckStatus
import com.zlo.mobile.core.model.GoalRecord
import com.zlo.mobile.core.ui.components.ZloPrimaryButton
import com.zlo.mobile.core.ui.components.ZloSecondaryButton
import com.zlo.mobile.core.ui.theme.GeistMono
import com.zlo.mobile.core.ui.theme.ZloTheme

/** Keep decisions above the composer, scrolling long requests within the available space. */
@Composable
internal fun AttentionStrip(
    modifier: Modifier,
    gate: GatePromptView?,
    requests: List<AgentRequestItem>,
    goal: GoalRecord?,
    busyActions: Set<String>,
    onResolveGate: (GatePromptView, GateResolution, Boolean, String?) -> Unit,
    onAnswerRequest: (AgentRequestItem, String?, Boolean) -> Unit,
    onRunCheck: () -> Unit,
    onStopRetrying: () -> Unit,
    onAnswerOnDesk: (() -> Unit)? = null,
) {
    if (gate == null && requests.isEmpty() && goal == null) return
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .animateContentSize(tween(160)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        gate?.let { GateCard(it, busy = "gate" in busyActions, onResolve = onResolveGate, onAnswerOnDesk) }
        requests.forEach { req ->
            AgentRequestCard(req, busy = "request:${req.id}" in busyActions, onAnswer = onAnswerRequest)
        }
        goal?.let { GoalStrip(it, busy = "goal" in busyActions, onRunCheck = onRunCheck, onStopRetrying = onStopRetrying) }
    }
}

@Composable
private fun AttentionCard(
    accent: Color,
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
            .border(1.dp, colors.borderStrong, RoundedCornerShape(14.dp)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(eyebrow, style = MaterialTheme.typography.labelLarge, color = accent)
                Spacer(Modifier.weight(1f))
                trailing?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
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
    onAnswerOnDesk: (() -> Unit)?,
) {
    val colors = ZloTheme.colors
    val question = gate.gateKind.equals("question", ignoreCase = true)
    var declining by remember(gate.gateRef) { mutableStateOf(false) }
    AttentionCard(
        accent = colors.statusNeedsInput,
        icon = Icons.Outlined.Shield,
        eyebrow = if (question) "Question" else "Approval needed",
        trailing = gate.capabilityId?.substringAfterLast('.')?.replace('_', ' '),
    ) {
        Text(gate.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
        gate.summary?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        }
        if (gate.details.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceCanvas)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                gate.details.forEach { d ->
                    Text(d.label, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                    Text(d.value, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = GeistMono),
                        color = colors.textPrimary)
                }
            }
        }
        if (question) {
            if (onAnswerOnDesk != null) {
                ZloSecondaryButton("Answer on the Desk", onAnswerOnDesk, Modifier.fillMaxWidth())
                return@AttentionCard
            }
            Text("Open this thread on your computer to answer.", style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary)
            return@AttentionCard
        }
        var always by remember(gate.gateRef) { mutableStateOf(false) }
        if (gate.allowAlways) {
            Row(Modifier.fillMaxWidth().toggleable(always, enabled = !busy, role = Role.Checkbox,
                onValueChange = { always = it }).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(always, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
                Text("Always allow this action", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ZloSecondaryButton("Deny", { declining = true }, Modifier.weight(1f), enabled = !busy)
            ZloPrimaryButton("Approve", { onResolve(gate, GateResolution.APPROVED, gate.allowAlways && always, null) },
                Modifier.weight(1f), enabled = !busy)
        }
    }
    if (declining) {
        var feedback by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { declining = false },
            title = { Text("Deny this action?") },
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
                }) { Text("Deny", color = colors.statusFailed) }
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
    val isLink = request.kind == "environment_link"
    if (!isSecret && !isLink) {
        AttentionCard(colors.statusNeedsInput, Icons.Outlined.HelpOutline, request.title ?: "Question") {
            request.prompt?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary) }
            Text("Open this thread on your computer to answer.", style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary)
        }
        return
    }
    AttentionCard(
        accent = colors.statusNeedsInput,
        icon = if (isSecret) Icons.Outlined.Key else Icons.Outlined.Link,
        eyebrow = if (isSecret) "Secret requested" else "Machine link requested",
    ) {
        Text(
            request.title ?: if (isSecret) "The agent needs a secret" else "The agent wants to link a machine",
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        request.prompt?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        }
        if (isSecret) {
            // Plain `remember` (not saveable): the secret never lands in the saved-state bundle.
            var value by remember(request.id) { mutableStateOf("") }
            var reveal by remember(request.id) { mutableStateOf(false) }
            OutlinedTextField(
                enabled = !busy,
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
                ZloSecondaryButton("Deny", { onAnswer(request, null, false) }, Modifier.weight(1f), enabled = !busy)
                ZloPrimaryButton("Submit",
                    onClick = {
                        val secret = value
                        reveal = false
                        value = ""
                        onAnswer(request, secret, true)
                    },
                    enabled = !busy && value.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            val targetEnvId = request.environmentId?.takeIf { it.isNotBlank() }
            request.hint?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            }
            if (targetEnvId == null) {
                Text(
                    "No target machine is linked yet. Pair the machine in ZLO first or decline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ZloSecondaryButton("Deny", { onAnswer(request, null, false) }, Modifier.weight(1f), enabled = !busy)
                if (targetEnvId != null) {
                    ZloPrimaryButton("Approve", { onAnswer(request, targetEnvId, true) },
                        Modifier.weight(1f), enabled = !busy)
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
    var expanded by remember(check?.revision, check?.status) { mutableStateOf(check?.status == GoalCheckStatus.AWAITING_APPROVAL) }
    val status = check?.status
    val (label, fg) = when (status) {
        GoalCheckStatus.AWAITING_APPROVAL -> "Awaiting approval" to colors.statusNeedsInput
        GoalCheckStatus.RUNNING, GoalCheckStatus.PENDING -> "Running" to colors.statusWorking
        GoalCheckStatus.PASSED -> "Passed" to colors.statusDone
        GoalCheckStatus.FAILED -> "Failed" to colors.statusFailed
        GoalCheckStatus.NEEDS_YOU -> "Needs you" to colors.statusNeedsInput
        GoalCheckStatus.STOPPED -> "Stopped" to colors.textSecondary
        GoalCheckStatus.NOT_RUN -> "Not run" to colors.textSecondary
        GoalCheckStatus.UNKNOWN, null -> "Goal" to colors.textSecondary
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, colors.hairline, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable { expanded = !expanded }.heightIn(min = 48.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp).animateContentSize(tween(160)), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Flag, null, tint = colors.statusPinned, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    goal.objective,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                    maxLines = if (expanded) Int.MAX_VALUE else 1,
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
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            if (check != null && expanded) {
                Text(
                    "$ ${check.command}" + if (check.attempts > 0) "  ·  attempt ${check.attempts}/${check.maxAttempts}" else "",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = GeistMono),
                    color = colors.textPrimary,
                )
                check.outputTail?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it.takeLast(800),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        maxLines = 10,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surfaceCanvas)
                            .padding(8.dp),
                    )
                }
            }
            val canRun = status == GoalCheckStatus.AWAITING_APPROVAL || status == GoalCheckStatus.FAILED ||
                status == GoalCheckStatus.NEEDS_YOU || status == GoalCheckStatus.STOPPED || status == GoalCheckStatus.NOT_RUN
            val canStop = status == GoalCheckStatus.RUNNING || status == GoalCheckStatus.PENDING ||
                status == GoalCheckStatus.FAILED || status == GoalCheckStatus.NEEDS_YOU
            if (check != null && ((canRun && expanded) || canStop)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canStop) {
                        ZloSecondaryButton("Stop retrying", onStopRetrying, enabled = !busy)
                    }
                    if (canRun && expanded) {
                        ZloPrimaryButton("Run check", onRunCheck, enabled = !busy)
                    }
                }
            }
        }
    }
}
