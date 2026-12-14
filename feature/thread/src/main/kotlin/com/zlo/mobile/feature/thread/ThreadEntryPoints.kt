package com.zlo.mobile.feature.thread

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.feature.thread.ui.ThreadScreenContent

@Composable
fun ThreadScreen(
    container: AppContainer,
    threadId: String,
    onBack: () -> Unit,
    onOpenThread: (String) -> Unit,
    onOpenInspector: (String) -> Unit,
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
    ThreadScreenContent(
        vm = vm,
        state = state,
        onBack = onBack,
        onOpenThread = onOpenThread,
        onOpenInspector = onOpenInspector,
    )
}
