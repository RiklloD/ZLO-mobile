package com.zlo.mobile

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlin.coroutines.cancellation.CancellationException

/** Where the app can be. [arg] is a thread, profile or shelf. */
internal enum class Place { CONNECT, INBOX, PROFILES, COMPUTERS, PROFILE, SEARCH, THREAD, DEVICES, NOTIFICATIONS }

internal data class Entry(val place: Place, val arg: String = "", val id: Int = 0) {
    /** The three tabs are always the same three, so each is as it was left. */
    val isTab get() = place == Place.INBOX || place == Place.PROFILES || place == Place.COMPUTERS
    val key get() = if (isTab) place.name else "$place#$id"
}

/** The way back, oldest first. A tab stands alone at its foot, and Back from another tab leads to the inbox. */
@Stable
internal class Navigator(start: List<Entry>, private var nextId: Int) {
    val stack = mutableStateListOf<Entry>().apply { addAll(start) }
    val top get() = stack.last()
    val before: Entry? get() = stack.getOrNull(stack.size - 2) ?: Entry(Place.INBOX).takeIf { top.isTab && top.place != Place.INBOX }

    fun open(place: Place, arg: String = "") {
        // Two quick taps on one row are one visit.
        if (top.place == place && top.arg == arg) return
        stack += Entry(place, arg, nextId++)
    }

    fun tab(place: Place) = reset(Entry(place))

    fun reset(entry: Entry) {
        stack.clear()
        stack += entry
    }

    fun back() {
        val to = before ?: return
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else reset(to)
    }

    companion object {
        val Saver = listSaver<Navigator, Any>(
            save = { n -> listOf<Any>(n.nextId) + n.stack.flatMap { listOf(it.place.name, it.arg, it.id) } },
            restore = { all -> Navigator(all.drop(1).chunked(3) { Entry(Place.valueOf(it[0] as String), it[1] as String, it[2] as Int) }, all[0] as Int) },
        )
    }
}

@Composable
internal fun rememberNavigator(start: () -> Place): Navigator =
    rememberSaveable(saver = Navigator.Saver) { Navigator(listOf(Entry(start())), 1) }

/** A view model store for each place on the way back, which outlive a turn of the phone. */
internal class Stores : ViewModel() {
    private val all = HashMap<String, ViewModelStore>()
    fun of(key: String) = object : ViewModelStoreOwner {
        override val viewModelStore = all.getOrPut(key, ::ViewModelStore)
    }

    fun keep(keys: Set<String>) = (all.keys - keys).forEach { all.remove(it)?.clear() }
    override fun onCleared() = all.values.forEach { it.clear() }
}

private const val GO_MS = 210
private const val FADE_MS = 90

/**
 * Draws the top of [nav]. Forward slides in a little and Back slides out, following the finger where
 * the phone has the gesture; between tabs nothing moves, because a tab is one press away, not one step.
 */
@Composable
internal fun NavDisplay(nav: Navigator, modifier: Modifier = Modifier, content: @Composable (Entry) -> Unit) {
    val stores: Stores = viewModel { Stores() }
    val saved = rememberSaveableStateHolder()
    val owners = remember { HashMap<String, ViewModelStoreOwner>() }
    val shown = remember { SeekableTransitionState(nav.top) }
    val transition = rememberTransition(shown, "nav")

    LaunchedEffect(nav.top) { if (shown.targetState != nav.top || shown.currentState != nav.top) shown.animateTo(nav.top) }
    PredictiveBackHandler(nav.before != null) { gesture ->
        val to = nav.before
        try {
            gesture.collect { if (to != null) shown.seekTo((it.progress * .8f).coerceIn(0f, 1f), to) }
            nav.back()
        } catch (e: CancellationException) {
            // The finger went back: so does the screen, unless the app moved on meanwhile.
            shown.snapTo(nav.top)
            throw e
        }
    }

    transition.AnimatedContent(
        modifier.fillMaxSize(),
        transitionSpec = {
            val from = initialState
            val to = targetState
            when {
                from.isTab && to.isTab -> EnterTransition.None togetherWith ExitTransition.None
                nav.stack.any { it.key == from.key } && nav.before?.key != to.key || to.id > from.id && !to.isTab ->
                    (slideInHorizontally(tween(GO_MS, easing = FastOutSlowInEasing)) { it / 7 } + fadeIn(tween(FADE_MS)))
                        .togetherWith(slideOutHorizontally(tween(GO_MS, easing = FastOutSlowInEasing)) { -it / 7 }).apply { targetContentZIndex = to.id.toFloat() }
                else -> EnterTransition.None
                    .togetherWith(slideOutHorizontally(tween(GO_MS, easing = FastOutSlowInEasing)) { it / 3 } + fadeOut(tween(GO_MS)))
                    .apply { targetContentZIndex = to.id.toFloat() - 1f }
            }
        },
        contentKey = { it.key },
    ) { entry ->
        val owner = owners.getOrPut(entry.key) { stores.of(entry.key) }
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            saved.SaveableStateProvider(entry.key) {
                Box(Modifier.fillMaxSize().background(ZloTheme.colors.surfaceCanvas)) { content(entry) }
            }
        }
    }

    // A place that was left for good takes what it held with it, once it is out of sight.
    LaunchedEffect(shown.currentState, shown.targetState, nav.stack.size) {
        if (shown.currentState != shown.targetState) return@LaunchedEffect
        val live = nav.stack.mapTo(hashSetOf(Place.INBOX.name, Place.PROFILES.name, Place.COMPUTERS.name)) { it.key }
        (owners.keys - live).forEach {
            owners.remove(it)
            saved.removeState(it)
        }
        stores.keep(live)
    }
}
