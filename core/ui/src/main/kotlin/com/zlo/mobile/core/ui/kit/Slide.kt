package com.zlo.mobile.core.ui.kit

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/** Where something the finger moves is. A drag sets it in the same event; it takes over from an animation at once. */
@Stable
internal class Slide(at: Float = 0f) {
    var value by mutableFloatStateOf(at)
        private set
    private var turn = 0

    fun drag(to: Float) {
        turn++
        value = to
    }

    suspend fun animateTo(target: Float, millis: Int) {
        val mine = ++turn
        animate(value, target, animationSpec = tween(millis, easing = FastOutSlowInEasing)) { now, _ -> if (turn == mine) value = now }
    }
}
