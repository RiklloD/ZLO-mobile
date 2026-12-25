package com.zlo.mobile.feature.inbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.kit.SnackbarHostState
import com.zlo.mobile.feature.inbox.domain.Shelf
import com.zlo.mobile.feature.inbox.mission.MissionViewModel
import com.zlo.mobile.feature.inbox.ui.InboxHome
import com.zlo.mobile.feature.inbox.ui.NewThreadSheet
import com.zlo.mobile.feature.inbox.ui.ProfileDetail
import com.zlo.mobile.feature.inbox.ui.ProfilesDirectory
import com.zlo.mobile.feature.inbox.ui.SearchArchive

/** Keeps [vm] in step with the computer while the app is in front, and says what came of its actions in [snackbar]. */
@Composable
fun MissionEffects(vm: MissionViewModel, snackbar: SnackbarHostState) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(vm, owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.runLiveSync() } }
    val undo by rememberUpdatedState(vm::undo)
    LaunchedEffect(vm, snackbar) {
        vm.actions.messages.collect { said ->
            val pressed = snackbar.show(said.text, "Undo".takeIf { said.undo != null }, long = said.isError)
            if (pressed) said.undo?.let(undo)
        }
    }
    LaunchedEffect(vm, snackbar) { vm.mission.messages.collect { snackbar.show(it.text, long = it.isError) } }
}

/**
 * The one list everything comes to: what waits for the person, with the answers, what came in, what
 * is at work, and the rest. Working, Snoozed and Settled are a press away on their own shelves.
 */
@Composable
fun InboxHomeScreen(
    container: AppContainer,
    mission: MissionViewModel,
    onOpenThread: (String) -> Unit,
    onOpenNova: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenHostSwitcher: () -> Unit,
    onStart: (profileId: String?) -> Unit,
    /** A shelf to turn to; asked for the one that is open, it goes back to its top. */
    shelf: Shelf? = null,
    onShelfShown: () -> Unit = {},
) = InboxHome(container, mission, onOpenThread, onOpenNova, onOpenSearch, onOpenHostSwitcher, onStart, shelf, onShelfShown)

/** Profiles by section, each with where it stands. */
@Composable
fun ProfilesScreen(
    container: AppContainer,
    mission: MissionViewModel,
    onOpenProfile: (String) -> Unit,
    onOpenNova: (String) -> Unit,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onStart: (profileId: String?) -> Unit,
) = ProfilesDirectory(container, mission, onOpenProfile, onOpenNova, onOpenHostSwitcher, onOpenSearch, onStart)

/** One profile: where it stands, what could come next, its threads, and what holds for all of them. */
@Composable
fun ProfileDetailScreen(
    container: AppContainer,
    mission: MissionViewModel,
    profileId: String,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenNova: (String) -> Unit,
    onStart: (profileId: String, words: String?) -> Unit,
) = ProfileDetail(container, mission, profileId, onBack, onOpenThread, onOpenNova, onStart)

/** Titles as they are typed, then the words of every conversation. */
@Composable
fun SearchArchiveScreen(container: AppContainer, mission: MissionViewModel, onBack: () -> Unit, onOpenThread: (String) -> Unit) =
    SearchArchive(container, mission, onBack, onOpenThread)

/** What to hand over, and to whom. Kept as a draft, and sent once however often it is tried. */
@Composable
fun NewThreadBottomSheet(
    container: AppContainer,
    mission: MissionViewModel,
    initialProfileId: String?,
    onDismiss: () -> Unit,
    onThreadCreated: (String) -> Unit,
    /** Words to begin with, from something that was suggested. */
    initialPrompt: String? = null,
) = NewThreadSheet(container, mission, initialProfileId, initialPrompt, onDismiss, onThreadCreated)
