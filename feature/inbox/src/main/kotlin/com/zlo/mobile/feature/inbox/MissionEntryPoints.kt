package com.zlo.mobile.feature.inbox

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.feature.inbox.mission.Desk
import com.zlo.mobile.feature.inbox.mission.Garden
import com.zlo.mobile.feature.inbox.mission.History
import com.zlo.mobile.feature.inbox.mission.MissionViewModel
import com.zlo.mobile.feature.inbox.mission.ProfileGarden
import com.zlo.mobile.feature.inbox.mission.Project
import com.zlo.mobile.feature.inbox.ui.InboxMessagesEffect
import com.zlo.mobile.feature.inbox.ui.LiveInboxSync
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult

/** Keeps [vm] in step with the computer while the app is in front, and says what came of its actions in [snackbar]. */
@Composable
fun MissionEffects(vm: MissionViewModel, snackbar: SnackbarHostState) {
    LiveInboxSync(vm)
    InboxMessagesEffect(vm.actions.messages, snackbar, vm::undo)
    val undo by rememberUpdatedState(vm.mission::undo)
    LaunchedEffect(vm, snackbar) {
        vm.mission.messages.collect { message ->
            snackbar.currentSnackbarData?.dismiss()
            val pressed = snackbar.showSnackbar(
                message.text, if (message.undo != null) "Undo" else null, withDismissAction = message.isError,
                duration = if (message.isError) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (pressed == SnackbarResult.ActionPerformed) undo(message)
        }
    }
}

/** The home: every profile as a planet with its projects. */
@Composable
fun GardenScreen(
    container: AppContainer,
    vm: MissionViewModel,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMonitorSettings: () -> Unit,
    onOpenThreads: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenProject: (String) -> Unit,
    onAskNova: (String) -> Unit,
    onStart: () -> Unit,
) = Garden(container, vm, onOpenHostSwitcher, onOpenSearch, onOpenMonitorSettings, onOpenThreads, onOpenProfile, onOpenProject, onAskNova, onStart)

/** Decisions, new results, the days ahead and what is at work. */
@Composable
fun DeskScreen(
    container: AppContainer,
    vm: MissionViewModel,
    onOpenHostSwitcher: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMonitorSettings: () -> Unit,
    onOpenThreads: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenProject: (String) -> Unit,
    onOpenThread: (String) -> Unit,
) = Desk(container, vm, onOpenHostSwitcher, onOpenSearch, onOpenMonitorSettings, onOpenThreads, onOpenProfile, onOpenProject, onOpenThread)

/** Results and settled work by day, of one profile or all. */
@Composable
fun HistoryScreen(
    container: AppContainer,
    vm: MissionViewModel,
    profileId: String?,
    onBack: (() -> Unit)?,
    onOpenProject: (String) -> Unit,
    onOpenThread: (String) -> Unit,
) = History(container, vm, profileId, onBack, onOpenProject, onOpenThread)

/** One project: its decisions, work, outcome and tasks. */
@Composable
fun ProjectScreen(
    container: AppContainer,
    vm: MissionViewModel,
    projectId: String,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onAskNova: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenChanges: (String) -> Unit,
) = Project(container, vm, projectId, onBack, onOpenThread, onAskNova, onOpenProfile, onOpenChanges)

/** One profile up close. */
@Composable
fun ProfileGardenScreen(
    vm: MissionViewModel,
    profileId: String,
    onBack: () -> Unit,
    onOpenProject: (String) -> Unit,
    onAskNova: (String) -> Unit,
    onOpenHistory: (String) -> Unit,
    onOpenConversations: (String) -> Unit,
    onStart: (profileId: String, words: String?) -> Unit,
) = ProfileGarden(vm, profileId, onBack, onOpenProject, onAskNova, onOpenHistory, onOpenConversations, onStart)
