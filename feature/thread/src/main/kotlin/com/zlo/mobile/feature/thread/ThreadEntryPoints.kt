package com.zlo.mobile.feature.thread

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.AttentionItem
import com.zlo.mobile.core.model.AttentionKind
import com.zlo.mobile.core.model.AttentionReply
import com.zlo.mobile.core.model.ThreadMoves
import com.zlo.mobile.core.model.isAnswerable
import com.zlo.mobile.feature.thread.ui.MovedNotice
import com.zlo.mobile.feature.thread.ui.ThreadScreenContent

@Composable
fun ThreadScreen(
    container: AppContainer,
    threadId: String,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenInspector: (String) -> Unit,
    /** Opens a thread on another saved computer: `(environmentId, threadId)`. */
    onOpenOnComputer: (String, String) -> Unit = { _, _ -> },
    /** Answers a question of Mission Control's that this conversation waits on. */
    onAnswer: ((AttentionItem, AttentionReply) -> Unit)? = null,
    /** What it is called whatever its thread says: Nova's conversation is Nova. */
    name: String? = null,
) {
    val vm: ThreadViewModel = viewModel(
        key = "thread:$threadId",
        factory = ThreadViewModel.Factory(container.repository, threadId),
    )
    // SSE + CLI polling run only while this screen is started (foregrounded).
    LifecycleStartEffect(vm) {
        vm.onForeground()
        onStopOrDispose { vm.onBackground() }
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val environments by container.connectionStore.environments.collectAsStateWithLifecycle()
    val activeId by container.connectionStore.activeEnvironmentId.collectAsStateWithLifecycle()
    // A thread sent to another computer is closed here: it says where it continues.
    val moved = state.inboxRow?.movedTo?.let { to ->
        val target = ThreadMoves.savedTarget(to, environments, activeId)
        MovedNotice(
            label = to.label.ifBlank { target?.label ?: "another computer" },
            onOpen = if (target != null && to.threadId.isNotBlank()) {
                { onOpenOnComputer(target.environmentId, to.threadId) }
            } else {
                null
            },
        )
    }
    val mission by container.repository.missionState.collectAsStateWithLifecycle()
    val question = mission.map?.attention.orEmpty().firstOrNull { it.threadId == threadId && it.kind == AttentionKind.QUESTION && it.isAnswerable }
    val project = remember(mission.map, threadId) {
        mission.map?.profiles?.firstNotNullOfOrNull { p -> (p.projects + p.parkedProjects).firstOrNull { it.leadThreadId == threadId } }
    }
    ThreadScreenContent(
        vm = vm,
        state = state.copy(data = state.data.copy(
            // The list the person came from has named it; the timeline often has no name yet.
            title = name ?: state.inboxRow?.title?.takeIf { it.isNotBlank() } ?: state.data.title,
            goal = state.data.goal?.takeUnless { it.check == null && it.objective.trim() == state.inboxRow?.title?.trim() },
        )),
        moved = moved,
        question = question.takeIf { onAnswer != null },
        questionFresh = mission.fresh,
        onAnswer = { item, reply -> onAnswer?.invoke(item, reply) },
        plan = project?.plan,
        doing = project?.liveVerb,
        next = project?.next.orEmpty(),
        onBack = onBack,
        onOpenThread = onOpenThread,
        onOpenInspector = onOpenInspector,
    )
}
