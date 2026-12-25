package com.zlo.mobile.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zlo.mobile.core.model.InboxStatus
import com.zlo.mobile.core.ui.kit.DitherSpinner
import com.zlo.mobile.core.ui.kit.Glyph
import com.zlo.mobile.core.ui.kit.Icon
import com.zlo.mobile.core.ui.theme.ZloTheme

/** What stands at the head of a row. Each has its own shape: colour never says it alone. */
enum class Mark(val label: String) {
    ASKS("Needs you"), STOPPED("Stopped"), NEW("New result"), AWAKE("Awake"), WORKING("Working"),
    WAITING("Waiting for the provider"), PAUSED("Interrupted"), HALTED("Stopped by you"), READ("Read"),
    ;

    companion object {
        fun of(status: InboxStatus?): Mark = when (status) {
            InboxStatus.NEEDS_INPUT -> ASKS
            InboxStatus.WORKING, InboxStatus.BACKGROUND -> WORKING
            InboxStatus.DONE -> NEW
            InboxStatus.WOKE -> AWAKE
            InboxStatus.FAILED -> STOPPED
            InboxStatus.INTERRUPTED -> PAUSED
            InboxStatus.LIMITED -> WAITING
            InboxStatus.STOPPED -> HALTED
            InboxStatus.UNKNOWN, null -> READ
        }
    }
}

@Composable
fun Mark.ink(): Color {
    val c = ZloTheme.colors
    return when (this) {
        Mark.ASKS -> c.statusNeedsInput
        Mark.STOPPED, Mark.PAUSED -> c.statusFailed
        Mark.NEW, Mark.AWAKE -> c.statusDone
        Mark.WORKING, Mark.WAITING -> c.statusWorking
        Mark.HALTED, Mark.READ -> c.textTertiary
    }
}

@Composable
fun StatusMark(mark: Mark, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    val ink = mark.ink()
    Box(modifier.size(size).semantics { contentDescription = mark.label }, Alignment.Center) {
        when (mark) {
            Mark.WORKING -> DitherSpinner(Modifier.size(size * .84f), ink)
            Mark.READ -> Box(Modifier.size(size * .3f).background(ink, CircleShape))
            else -> Icon(
                when (mark) {
                    Mark.ASKS -> Glyph.Help
                    Mark.STOPPED -> Glyph.Alert
                    Mark.AWAKE -> Glyph.Sun
                    Mark.WAITING -> Glyph.Clock
                    Mark.PAUSED -> Glyph.Pause
                    Mark.HALTED -> Glyph.Halt
                    else -> Glyph.Done
                }, null, Modifier.size(size), tint = ink,
            )
        }
    }
}
