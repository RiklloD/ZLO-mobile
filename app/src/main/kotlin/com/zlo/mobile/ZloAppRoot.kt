package com.zlo.mobile

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.ThreadMoveState
import com.zlo.mobile.core.ui.components.ZloBottomBar
import com.zlo.mobile.core.ui.components.ZloTab
import com.zlo.mobile.core.ui.kit.SnackbarHost
import com.zlo.mobile.core.ui.kit.SnackbarHostState
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.connect.ComputersScreen
import com.zlo.mobile.feature.connect.ConnectScreen
import com.zlo.mobile.feature.connect.DevicesScreen
import com.zlo.mobile.feature.connect.HostSwitcherSheet
import com.zlo.mobile.feature.inbox.InboxHomeScreen
import com.zlo.mobile.feature.inbox.MissionEffects
import com.zlo.mobile.feature.inbox.NewThreadBottomSheet
import com.zlo.mobile.feature.inbox.ProfileDetailScreen
import com.zlo.mobile.feature.inbox.ProfilesScreen
import com.zlo.mobile.feature.inbox.SearchArchiveScreen
import com.zlo.mobile.feature.inbox.domain.Shelf
import com.zlo.mobile.feature.inbox.mission.MissionViewModel
import com.zlo.mobile.feature.inbox.mission.NovaCue
import com.zlo.mobile.feature.inspector.ThreadInspectorSheet
import com.zlo.mobile.feature.notify.MonitorSettingsScreen
import com.zlo.mobile.feature.thread.ThreadScreen
import kotlinx.coroutines.launch

private val Tabs = mapOf(ZloTab.Inbox to Place.INBOX, ZloTab.Profiles to Place.PROFILES, ZloTab.Computers to Place.COMPUTERS)

/** Something to hand over: to a profile, perhaps in words that were suggested. */
private data class Start(val profileId: String?, val words: String? = null)

@Composable
fun ZloAppRoot(container: AppContainer, deepLinkUri: String?, onConsumeDeepLink: () -> Unit) {
    val environments by container.connectionStore.environments.collectAsStateWithLifecycle()
    val paired = environments.isNotEmpty()
    val nav = rememberNavigator { if (container.connectionStore.environments.value.isEmpty()) Place.CONNECT else Place.INBOX }

    // One for the whole app: an answer given on one screen is gone from every other.
    val mission: MissionViewModel = viewModel { MissionViewModel(container) }
    val ui by mission.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    if (paired) MissionEffects(mission, snackbar)

    var bar by remember { mutableIntStateOf(0) }
    var switching by remember { mutableStateOf(false) }
    var start by remember { mutableStateOf<Start?>(null) }
    var inspected by remember { mutableStateOf<String?>(null) }
    var pairLink by remember { mutableStateOf<String?>(null) }
    var pairByCamera by remember { mutableStateOf(false) }
    var shelf by remember { mutableStateOf<Shelf?>(null) }
    var novaThreadId by rememberSaveable { mutableStateOf<String?>(null) }

    fun openThread(threadId: String) = nav.open(Place.THREAD, threadId)
    fun openNova(threadId: String) {
        novaThreadId = threadId
        openThread(threadId)
    }
    fun openShelf(to: Shelf) {
        shelf = to
        nav.tab(Place.INBOX)
    }
    fun pair(link: String? = null, camera: Boolean = false) {
        pairLink = link
        pairByCamera = camera
        nav.open(Place.CONNECT)
    }

    // A thread on another saved computer: that computer becomes the active one first.
    val scope = rememberCoroutineScope()
    fun openOnComputer(environmentId: String, threadId: String) {
        scope.launch {
            container.connectionStore.setActiveEnvironment(environmentId)
            inspected = null
            nav.tab(Place.INBOX)
            openThread(threadId)
        }
    }

    // "Continue on <computer>": once the thread is whole there, it opens there.
    val threadMove by container.repository.threadMove.collectAsStateWithLifecycle()
    LaunchedEffect(threadMove) {
        val arrived = threadMove as? ThreadMoveState.Arrived ?: return@LaunchedEffect
        container.repository.clearThreadMove()
        openOnComputer(arrived.toEnvironmentId, arrived.arrivedThreadId)
    }

    // Without a computer there is only the way to one.
    LaunchedEffect(paired) {
        if (!paired) {
            switching = false
            start = null
            inspected = null
            if (nav.top.place != Place.CONNECT) nav.reset(Entry(Place.CONNECT))
        }
    }

    LaunchedEffect(deepLinkUri) {
        val raw = deepLinkUri ?: return@LaunchedEffect
        val link = runCatching { Uri.parse(raw) }.getOrNull()
        when {
            link?.scheme == "zlo" && link.host == "thread" -> link.lastPathSegment?.takeIf { it.isNotBlank() && paired }?.let(::openThread)
            raw.contains("/pair") || link?.host == "pair" -> pair(raw)
        }
        onConsumeDeepLink()
    }

    // What Nova asks the app to do. Where she points counts only in her own conversation.
    val directive by mission.nova.collectAsStateWithLifecycle()
    fun isNova(threadId: String) = threadId == novaThreadId || threadId == ui.map?.novaThreadId
    val withNova = nav.top.place == Place.THREAD && isNova(nav.top.arg)
    val cue = directive?.takeIf { it.environmentId == ui.environmentId }?.let { NovaCue.of(it, ui.map, withNova) }
    // What isn't for this moment is gone: it must not turn up when the person next talks to her.
    LaunchedEffect(directive?.id) { directive?.let { if (cue == null) mission.dismissNova(it.id) } }

    Column(Modifier.fillMaxSize().background(ZloTheme.colors.surfaceCanvas).statusBarsPadding()) {
        val tab = Tabs.entries.firstOrNull { it.value == nav.top.place }?.key
        Box(Modifier.weight(1f).fillMaxWidth()) {
            NavDisplay(nav) { entry -> Page(entry, ui.map?.attention?.size ?: 0, { bar = it }, { if (it == entry.place && it == Place.INBOX) openShelf(Shelf.INBOX) else nav.tab(it) }) {
                when (entry.place) {
                    Place.CONNECT -> ConnectScreen(
                        container, initialDeepLinkUri = pairLink, startWithScanner = pairByCamera,
                        onConnected = {
                            pairLink = null
                            pairByCamera = false
                            nav.tab(Place.INBOX)
                        },
                        onClose = if (paired) nav::back else null,
                    )
                    Place.INBOX -> InboxHomeScreen(container, mission, ::openThread, ::openNova, { nav.open(Place.SEARCH) }, { switching = true }, { start = Start(it) }, shelf, { shelf = null })
                    Place.PROFILES -> ProfilesScreen(container, mission, { nav.open(Place.PROFILE, it) }, ::openNova, { switching = true }, { nav.open(Place.SEARCH) }) { start = Start(it) }
                    Place.COMPUTERS -> ComputersScreen(container, { nav.open(Place.DEVICES) }, { nav.open(Place.NOTIFICATIONS) }, { nav.tab(Place.INBOX) })
                    Place.PROFILE -> ProfileDetailScreen(container, mission, entry.arg, nav::back, ::openThread, ::openNova) { id, words -> start = Start(id, words) }
                    Place.SEARCH -> SearchArchiveScreen(container, mission, nav::back, ::openThread)
                    Place.THREAD -> ThreadScreen(
                        container, entry.arg, nav::back, ::openThread, { inspected = it }, ::openOnComputer,
                        onAnswer = { item, reply -> mission.mission.answer(item, reply) },
                        name = "Nova".takeIf { isNova(entry.arg) },
                    )
                    Place.DEVICES -> DevicesScreen(container, nav::back)
                    Place.NOTIFICATIONS -> MonitorSettingsScreen(container, nav::back, { nav.open(Place.DEVICES) })
                }
            } }
            directive?.let { heard ->
                if (cue != null) NovaBanner(
                    cue, heard.id,
                    onStart = { what, actionId, done ->
                        mission.mission.confirmStart(heard.environmentId, what, actionId) { ok ->
                            if (ok) mission.dismissNova(heard.id)
                            done()
                        }
                    },
                    onGo = { way ->
                        mission.dismissNova(heard.id)
                        when (way) {
                            is NovaCue.Way.Profile -> nav.open(Place.PROFILE, way.profileId)
                            is NovaCue.Way.Project -> openThread(way.threadId)
                            is NovaCue.Way.Thread -> openThread(way.threadId)
                            is NovaCue.Way.History -> openShelf(Shelf.SETTLED)
                            NovaCue.Way.Inbox -> openShelf(Shelf.INBOX)
                            NovaCue.Way.Computers -> nav.tab(Place.COMPUTERS)
                        }
                    },
                    onDismiss = { mission.dismissNova(heard.id) },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp),
                )
            }
            Column(if (tab == null) Modifier.align(Alignment.BottomCenter).navigationBarsPadding() else Modifier.align(Alignment.BottomCenter).padding(bottom = with(LocalDensity.current) { bar.toDp() })) {
                SnackbarHost(snackbar)
                threadMove?.takeIf { it !is ThreadMoveState.Arrived }?.let { move ->
                    ThreadMoveBanner(move, { container.repository.moveThread(move.threadId, move.title, move.toEnvironmentId) }, container.repository::clearThreadMove)
                }
            }
        }
    }

    if (switching) HostSwitcherSheet(
        container, { switching = false },
        onAddHost = { switching = false; pair() },
        onScanQr = { switching = false; pair(camera = true) },
        onManageDevices = { switching = false; nav.open(Place.DEVICES) },
    )
    start?.let { s ->
        NewThreadBottomSheet(container, mission, s.profileId, { start = null }, {
            start = null
            if (isNova(it)) openNova(it) else openThread(it)
        }, s.words)
    }
    inspected?.let { id ->
        ThreadInspectorSheet(container, id, { inspected = null }) {
            inspected = null
            openThread(it)
        }
    }
}

/** One place, whole: a tab carries the bar at its foot, so both leave and come back as one. */
@Composable
private fun Page(entry: Entry, waiting: Int, onBar: (Int) -> Unit, onTab: (Place) -> Unit, content: @Composable () -> Unit) {
    val tab = Tabs.entries.firstOrNull { it.value == entry.place }?.key
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().then(if (tab == null) Modifier.navigationBarsPadding() else Modifier.consumeWindowInsets(WindowInsets.navigationBars))) { content() }
        if (tab != null) Box(Modifier.onSizeChanged { onBar(it.height) }) { ZloBottomBar(tab, waiting) { onTab(Tabs.getValue(it)) } }
    }
}
