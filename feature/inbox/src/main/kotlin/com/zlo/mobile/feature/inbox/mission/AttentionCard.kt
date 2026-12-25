package com.zlo.mobile.feature.inbox.mission

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.AttentionChoice
import com.zlo.mobile.core.model.AttentionItem
import com.zlo.mobile.core.model.AttentionKind
import com.zlo.mobile.core.model.AttentionReply
import com.zlo.mobile.core.model.replyFor
import com.zlo.mobile.core.model.replyInWords
import com.zlo.mobile.core.model.takesWords
import com.zlo.mobile.core.ui.components.ZloPrimaryButton
import com.zlo.mobile.core.ui.components.ZloSecondaryButton
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.theme.GeistMono
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.inbox.domain.ReasonPreview

private const val LINES = 10

/**
 * One decision: whose it is, the question, exactly what a yes would let through, and the answers.
 *
 * The desktop's safety rule holds here too. On whatever lets something through (an approval, a
 * sign-in, a secret, a link) every answer has the same weight and nothing is suggested; only a
 * question, a failed check or a stopped turn may show what the agent recommends.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AttentionCard(
    item: AttentionItem,
    profileName: String?,
    now: Long,
    /** False while the computer has not confirmed that this still stands. */
    enabled: Boolean,
    onAnswer: (AttentionReply) -> Unit,
    onOpenThread: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenProject: (() -> Unit)? = null,
) {
    val c = ZloTheme.colors
    val shape = RoundedCornerShape(Radius.card)
    val ink = if (item.kind.stopped) c.statusFailed else c.statusNeedsInput
    Column(
        modifier.fillMaxWidth().background(c.surfaceCard, shape).border(ZloTheme.hairline, c.borderStrong, shape)
            .padding(start = Space.lg, end = Space.lg, top = Space.lg, bottom = Space.xs),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Icon(
                when (item.kind) {
                    AttentionKind.APPROVAL, AttentionKind.CLI_APPROVAL -> Icons.Outlined.Shield
                    AttentionKind.SIGN_IN, AttentionKind.SECRET -> Icons.Outlined.Key
                    AttentionKind.LINK_COMPUTER -> Icons.Outlined.Link
                    AttentionKind.CHECK_FAILED -> Icons.Outlined.Flag
                    AttentionKind.BROKEN -> Icons.Outlined.ErrorOutline
                    AttentionKind.QUESTION, AttentionKind.UNKNOWN -> Icons.AutoMirrored.Outlined.HelpOutline
                }, null, Modifier.size(18.dp), tint = ink,
            )
            Text(Garden.kindLabel(item.kind), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = ink)
            Text(Garden.span(item.raisedAt, now), style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
        }
        val from = listOfNotNull(profileName, item.projectTitle.ifBlank { null }, item.subagentTitle ?: item.taskTitle).joinToString(" · ")
        Text(from, style = MaterialTheme.typography.labelMedium, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(item.approval?.question?.ifBlank { null } ?: item.question, Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        item.approval?.exactly?.takeIf { it.isNotBlank() }?.let { Exactly(it, item.sourceRef) }
        item.approval?.change?.takeIf { it.isNotBlank() }?.let { Exactly(it, item.sourceRef + "-change", diff = true) }
        item.why?.takeIf { it.isNotBlank() }?.let { why ->
            if (item.kind == AttentionKind.CHECK_FAILED) Exactly(why.trimEnd().takeLast(2_000), item.sourceRef + "-why", fromEnd = true)
            else Text(if (item.kind.stopped) ReasonPreview.firstProse(why) ?: why else why, style = MaterialTheme.typography.bodyMedium,
                color = c.textSecondary, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        if (item.blocks > 0) Text(if (item.blocks == 1) "1 other task waits for this." else "${item.blocks} other tasks wait for this.",
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary)

        val answers = item.choices.mapNotNull { choice -> item.replyFor(choice.id)?.let { choice to it } }
        if (item.kind == AttentionKind.QUESTION) {
            answers.forEach { (choice, reply) ->
                Option(choice, suggested = choice.id == item.novaSuggestion, enabled) { onAnswer(reply) }
            }
            if (item.takesWords) OwnWords(item, enabled, onAnswer)
        } else if (answers.isNotEmpty()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                answers.forEach { (choice, reply) ->
                    if (choice.recommended && !item.kind.letsThrough) ZloPrimaryButton(choice.label, { onAnswer(reply) }, enabled = enabled)
                    else ZloSecondaryButton(choice.label, { onAnswer(reply) }, enabled = enabled)
                }
            }
        }
        val elsewhere = when (item.kind) {
            AttentionKind.SIGN_IN -> "Sign in on the computer: the page returns there."
            AttentionKind.SECRET -> "Open the conversation to type it. It goes straight to the computer."
            AttentionKind.LINK_COMPUTER -> "Open the conversation to choose."
            AttentionKind.QUESTION -> "It asks more than one thing. Answer its form in ZLO on the computer.".takeIf { answers.isEmpty() && !item.takesWords }
            AttentionKind.UNKNOWN -> "This app doesn't know this kind yet. Answer it on the computer."
            else -> "It is shown in full in its conversation.".takeIf { answers.isEmpty() }
        }
        if (elsewhere != null) Text(elsewhere, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        // The words of a quiet button stand on the card's own edge.
        FlowRow(Modifier.offset(x = -Space.md)) {
            ZloTextButton("Open conversation", onOpenThread)
            if (onOpenProject != null) ZloTextButton("Open project", onOpenProject)
        }
    }
}

/** Nobody should allow what they cannot see: long requests open in place, and nothing is cut without saying so. */
@Composable
private fun Exactly(text: String, key: String, diff: Boolean = false, fromEnd: Boolean = false) {
    val c = ZloTheme.colors
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val lines = remember(text) { text.trimEnd().lines() }
    // A line may wrap: the measure is letters too.
    val long = lines.size > LINES || text.length > LINES * 60
    val shown = when {
        open || !long -> lines
        lines.size > LINES -> if (fromEnd) lines.takeLast(LINES) else lines.take(LINES)
        else -> listOf(if (fromEnd) "…" + text.takeLast(LINES * 50) else text.take(LINES * 50) + "…")
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.field)).background(c.surfaceCanvas).padding(Space.md)) {
        SelectionContainer {
            Text(
                buildAnnotatedString {
                    shown.forEachIndexed { i, line ->
                        if (i > 0) append("\n")
                        val ink = if (!diff) c.textPrimary else when (line.firstOrNull()) { '+' -> c.diffAdded; '-', '−' -> c.diffRemoved; else -> c.textPrimary }
                        withStyle(SpanStyle(color = ink)) { append(line) }
                    }
                },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = GeistMono),
            )
        }
        if (long) ZloTextButton(if (open) "Show less" else if (lines.size > LINES) "Show all ${lines.size} lines" else "Show all of it", { open = !open })
    }
}

@Composable
private fun Option(choice: AttentionChoice, suggested: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = ZloTheme.colors
    val shape = RoundedCornerShape(Radius.field)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(c.surfaceElevated)
            .border(ZloTheme.stroke, if (choice.recommended) c.textSecondary else c.borderStrong, shape)
            .clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = Space.md, vertical = Space.sm),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(choice.label, style = MaterialTheme.typography.titleSmall, color = if (enabled) c.textPrimary else c.textSecondary)
        val more = listOfNotNull(choice.description?.takeIf { it.isNotBlank() }, "Recommended".takeIf { choice.recommended }, "Nova suggests this".takeIf { suggested })
        if (more.isNotEmpty()) Text(more.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
    }
}

@Composable
private fun OwnWords(item: AttentionItem, enabled: Boolean, onAnswer: (AttentionReply) -> Unit) {
    var words by rememberSaveable(item.sourceRef) { mutableStateOf("") }
    val reply = item.replyInWords(words)
    OutlinedTextField(
        words, { words = it }, Modifier.fillMaxWidth(), enabled = enabled, maxLines = 5, shape = RoundedCornerShape(Radius.field),
        placeholder = { Text(if (item.choices.isEmpty()) "Your answer" else "Or in your own words") }, textStyle = MaterialTheme.typography.bodyMedium,
    )
    if (reply != null) ZloPrimaryButton("Answer", { onAnswer(reply) }, Modifier.fillMaxWidth(), enabled)
}
