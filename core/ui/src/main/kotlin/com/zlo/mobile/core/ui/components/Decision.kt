package com.zlo.mobile.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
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
import com.zlo.mobile.core.ui.kit.FilledIconButton
import com.zlo.mobile.core.ui.kit.Glyph
import com.zlo.mobile.core.ui.kit.HorizontalDivider
import com.zlo.mobile.core.ui.kit.Icon
import com.zlo.mobile.core.ui.kit.OutlinedTextField
import com.zlo.mobile.core.ui.kit.Text
import com.zlo.mobile.core.ui.theme.GeistMono
import com.zlo.mobile.core.ui.theme.Radius
import com.zlo.mobile.core.ui.theme.Space
import com.zlo.mobile.core.ui.theme.ZloTheme

private const val LINES = 8

/** What is asked, in the asker's words. */
val AttentionItem.asked: String get() = approval?.question?.ifBlank { null } ?: question

/**
 * What a decision needs to be made where it is seen: exactly what a yes lets through, and the answers.
 *
 * The desktop's safety rule holds here too. On whatever lets something through (an approval, a
 * sign-in, a secret, a link) every answer has the same weight and nothing is suggested; only a
 * question, a failed check or a stopped turn may show what the agent recommends.
 */
@Composable
fun DecisionBody(
    item: AttentionItem,
    /** False while the computer has not confirmed that this still stands. */
    enabled: Boolean,
    onAnswer: (AttentionReply) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ZloTheme.colors
    val haptics = LocalHapticFeedback.current
    val answer: (AttentionReply) -> Unit = {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        onAnswer(it)
    }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        item.why?.takeIf { it.isNotBlank() }?.let { why ->
            if (item.kind == AttentionKind.CHECK_FAILED) Exactly(why.trimEnd().takeLast(2_000), item.sourceRef + "-why", fromEnd = true)
            else Text(why, style = ZloTheme.type.bodyMedium, color = c.textSecondary, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        item.approval?.exactly?.takeIf { it.isNotBlank() }?.let { Exactly(it, item.sourceRef) }
        item.approval?.change?.takeIf { it.isNotBlank() }?.let { Exactly(it, item.sourceRef + "-change", diff = true) }
        if (item.blocks > 0) Text(if (item.blocks == 1) "1 other task waits for this" else "${item.blocks} other tasks wait for this",
            style = ZloTheme.type.bodySmall, color = c.textSecondary)

        val answers = remember(item) { item.choices.mapNotNull { choice -> item.replyFor(choice.id)?.let { choice to it } } }
        if (item.kind == AttentionKind.QUESTION) {
            if (answers.isNotEmpty() || item.takesWords) Choices(item, answers, enabled, answer)
        } else if (answers.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Space.sm)) {
                answers.forEach { (choice, reply) ->
                    val each = Modifier.weight(1f)
                    if (choice.recommended && !item.kind.letsThrough) ZloPrimaryButton(choice.label, { answer(reply) }, each, enabled)
                    else ZloSecondaryButton(choice.label, { answer(reply) }, each, enabled)
                }
            }
        }
        val elsewhere = when (item.kind) {
            AttentionKind.SIGN_IN -> "Sign in on the computer: the page returns there."
            AttentionKind.SECRET -> "Open it to type the secret. It goes straight to the computer."
            AttentionKind.LINK_COMPUTER -> "Open it to choose."
            AttentionKind.QUESTION -> "It asks more than one thing. Answer its form in ZLO on the computer.".takeIf { answers.isEmpty() && !item.takesWords }
            AttentionKind.UNKNOWN -> "This app doesn't know this kind yet. Answer it on the computer."
            else -> "Open the conversation to see all of it.".takeIf { answers.isEmpty() }
        }
        if (elsewhere != null) Text(elsewhere, style = ZloTheme.type.bodySmall, color = c.textSecondary)
    }
}

/** The answers to a question are one list, and the person's own words are its last line. */
@Composable
private fun Choices(item: AttentionItem, answers: List<Pair<AttentionChoice, AttentionReply>>, enabled: Boolean, answer: (AttentionReply) -> Unit) {
    val c = ZloTheme.colors
    val shape = RoundedCornerShape(Radius.card)
    var words by rememberSaveable(item.sourceRef) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().clip(shape).background(c.surfaceCard).border(ZloTheme.stroke, c.borderStrong, shape)) {
        answers.forEachIndexed { i, (choice, reply) ->
            if (i > 0) HorizontalDivider(color = c.hairline)
            Row(
                Modifier.fillMaxWidth().clickable(enabled, role = Role.Button) { answer(reply) }.heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                Arrangement.spacedBy(Space.md), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(choice.label, style = ZloTheme.type.titleSmall, color = if (enabled) c.textPrimary else c.textTertiary)
                    choice.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = ZloTheme.type.bodySmall, color = c.textSecondary) }
                }
                val said = when {
                    choice.id == item.novaSuggestion -> "Nova's pick"
                    choice.recommended -> "Recommended"
                    else -> null
                }
                if (said != null) Text(said, style = ZloTheme.type.labelMedium, color = c.textSecondary)
            }
        }
        if (item.takesWords) {
            if (answers.isNotEmpty()) HorizontalDivider(color = c.hairline)
            val reply = item.replyInWords(words)
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = if (reply == null) 14.dp else 0.dp), verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(words, { words = it }, Modifier.weight(1f), enabled, maxLines = 5, quiet = true, textStyle = ZloTheme.type.bodyMedium,
                    placeholder = { Text(if (answers.isEmpty()) "Your answer" else "Or in your own words") })
                if (reply != null) FilledIconButton({ answer(reply) }, enabled = enabled) { Icon(Glyph.Up, "Answer") }
            }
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
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.field)).background(c.surfaceCard).padding(horizontal = Space.md, vertical = 10.dp)) {
        SelectionContainer {
            Text(
                buildAnnotatedString {
                    shown.forEachIndexed { i, line ->
                        if (i > 0) append("\n")
                        val ink = if (!diff) c.textPrimary else when (line.firstOrNull()) { '+' -> c.diffAdded; '-', '−' -> c.diffRemoved; else -> c.textPrimary }
                        withStyle(SpanStyle(color = ink)) { append(line) }
                    }
                },
                style = ZloTheme.type.bodySmall.copy(fontFamily = GeistMono),
            )
        }
        if (long) Box(Modifier.clickable { open = !open }.heightIn(min = 44.dp), Alignment.CenterStart) {
            Text(if (open) "Show less" else if (lines.size > LINES) "Show all ${lines.size} lines" else "Show all of it", style = ZloTheme.type.labelLarge)
        }
    }
}
