package com.zlo.mobile

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.MissionSupport
import com.zlo.mobile.core.model.ThreadMoveState
import com.zlo.mobile.core.ui.components.ZloBottomBar
import com.zlo.mobile.core.ui.components.ZloTab
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.connect.ComputersScreen
import com.zlo.mobile.feature.connect.ConnectScreen
import com.zlo.mobile.feature.connect.DevicesScreen
import com.zlo.mobile.feature.connect.HostSwitcherSheet
import com.zlo.mobile.feature.inbox.DeskScreen
import com.zlo.mobile.feature.inbox.GardenScreen
import com.zlo.mobile.feature.inbox.HistoryScreen
import com.zlo.mobile.feature.inbox.InboxHomeScreen
import com.zlo.mobile.feature.inbox.MissionEffects
import com.zlo.mobile.feature.inbox.NewThreadBottomSheet
import com.zlo.mobile.feature.inbox.ProfileDetailScreen
import com.zlo.mobile.feature.inbox.ProfilesScreen
import com.zlo.mobile.feature.inbox.ProfileGardenScreen
import com.zlo.mobile.feature.inbox.ProjectScreen
import com.zlo.mobile.feature.inbox.SearchArchiveScreen
import com.zlo.mobile.feature.inbox.mission.MissionViewModel
import com.zlo.mobile.feature.inbox.mission.NovaCue
import com.zlo.mobile.feature.inspector.ThreadInspectorSheet
import com.zlo.mobile.feature.notify.MonitorSettingsScreen
import com.zlo.mobile.feature.thread.ThreadScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private object Routes {
    const val CONNECT = "connect"

    /** The Garden, or the inbox of a computer from before Mission Control. */
    const val HOME = "home"
    const val DESK = "desk"
    const val HISTORY = "history"
    const val PROFILE_HISTORY = "history/{profileId}"
    const val PLANET = "planet/{profileId}"
    const val PROJECT = "project/{projectId}"
    const val THREADS = "threads"
    const val PROFILES = "profiles"
    const val COMPUTERS = "computers"
    const val PROFILE_DETAIL = "profile/{profileId}"
    const val SEARCH = "search"
    const val THREAD = "thread/{threadId}"
    const val DEVICES = "devices"
    const val MONITOR_SETTINGS = "monitor_settings"

    /** What only a computer with Mission Control has. */
    val mission = setOf(DESK, HISTORY, PROFILE_HISTORY, PLANET, PROJECT, THREADS)

    fun profileHistory(profileId: String) = "history/${Uri.encode(profileId)}"
    fun planet(profileId: String) = "planet/${Uri.encode(profileId)}"
    fun project(projectId: String) = "project/${Uri.encode(projectId)}"
    fun profileDetail(profileId: String) = "profile/${Uri.encode(profileId)}"
    fun thread(threadId: String) = "thread/${Uri.encode(threadId)}"
}

@Composable
fun ZloAppRoot(
    container: AppContainer,
    deepLinkUri: String?,
    onConsumeDeepLink: () -> Unit,
) {
    val navController = rememberNavController()
    val environments by container.connectionStore.environments.collectAsState()
    val hasEnvironment = environments.isNotEmpty()
    // Keep startDestination stable across the lifetime of NavHost so pairing the
    // first machine doesn't recreate the graph mid-navigation.
    val initialStartDestination = remember {
        if (container.connectionStore.environments.value.isNotEmpty()) Routes.HOME else Routes.CONNECT
    }

    var showHostSwitcher by remember { mutableStateOf(false) }
    var newThreadProfileId by remember { mutableStateOf<String?>(null) }
    var newThreadWords by remember { mutableStateOf<String?>(null) }
    var showNewThreadSheet by remember { mutableStateOf(false) }
    fun start(profileId: String?, words: String? = null) {
        newThreadProfileId = profileId
        newThreadWords = words
        showNewThreadSheet = true
    }

    // One for the whole app: an answer given on one screen is gone from every other.
    val mission: MissionViewModel = viewModel { MissionViewModel(container) }
    val garden by mission.ui.collectAsStateWithLifecycle()
    val classic = garden.support == MissionSupport.UNSUPPORTED
    val snackbar = remember { SnackbarHostState() }
    if (hasEnvironment) MissionEffects(mission, snackbar)
    var inspectorThreadId by remember { mutableStateOf<String?>(null) }
    var connectDeepLink by remember { mutableStateOf<String?>(null) }
    var connectStartScanner by remember { mutableStateOf(false) }

    // A thread on another saved computer: that computer becomes the active one first.
    val scope = rememberCoroutineScope()
    fun openOnComputer(environmentId: String, threadId: String) {
        scope.launch {
            container.connectionStore.setActiveEnvironment(environmentId)
            inspectorThreadId = null
            navController.navigate(Routes.thread(threadId)) {
                popUpTo(Routes.HOME)
                launchSingleTop = true
            }
        }
    }

    // "Continue on <computer>": once the thread is whole there, it opens there.
    val threadMove by container.repository.threadMove.collectAsState()
    LaunchedEffect(threadMove) {
        val arrived = threadMove as? ThreadMoveState.Arrived ?: return@LaunchedEffect
        container.repository.clearThreadMove()
        openOnComputer(arrived.toEnvironmentId, arrived.arrivedThreadId)
    }

    // If the user removes their last saved ZLO host, cleanly return to Connect.
    LaunchedEffect(hasEnvironment) {
        if (!hasEnvironment) {
            showHostSwitcher = false
            showNewThreadSheet = false
            inspectorThreadId = null
            // Scaffold subcomposes NavHost during layout. Wait for its initial destination.
            if (navController.currentBackStackEntryFlow.first().destination.route != Routes.CONNECT) {
                navController.navigate(Routes.CONNECT) {
                    popUpTo(0) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(deepLinkUri, hasEnvironment) {
        val raw = deepLinkUri ?: return@LaunchedEffect
        navController.currentBackStackEntryFlow.first()
        val parsed = runCatching { Uri.parse(raw) }.getOrNull()
        when {
            parsed?.scheme == "zlo" && parsed.host == "thread" -> {
                val tid = parsed.lastPathSegment
                if (!tid.isNullOrBlank() && hasEnvironment) {
                    navController.navigate(Routes.thread(tid)) {
                        launchSingleTop = true
                    }
                }
            }
            raw.contains("/pair") || parsed?.host == "pair" -> {
                connectStartScanner = false
                connectDeepLink = raw
                navController.navigate(Routes.CONNECT) {
                    launchSingleTop = true
                }
            }
        }
        onConsumeDeepLink()
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val tabs = if (classic) {
        mapOf(ZloTab.Inbox to Routes.HOME, ZloTab.Profiles to Routes.PROFILES, ZloTab.Computers to Routes.COMPUTERS)
    } else {
        mapOf(ZloTab.Garden to Routes.HOME, ZloTab.Desk to Routes.DESK, ZloTab.History to Routes.HISTORY, ZloTab.Computers to Routes.COMPUTERS)
    }
    val selected = tabs.entries.firstOrNull { it.value == currentRoute }?.key

    // The other computer has no such place (the app moved to it, or it answered only now).
    LaunchedEffect(classic, currentRoute) {
        val astray = if (classic) currentRoute in Routes.mission else currentRoute == Routes.PROFILES
        if (astray) navController.navigate(Routes.HOME) {
            popUpTo(Routes.HOME) { inclusive = true }
            launchSingleTop = true
        }
    }

    fun openThread(threadId: String) = navController.navigate(Routes.thread(threadId))
    fun openProject(projectId: String) = navController.navigate(Routes.project(projectId))
    fun openPlanet(profileId: String) = navController.navigate(Routes.planet(profileId))
    fun openTab(route: String) = navController.navigate(route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    // What Nova asks the app to do. Where she points counts only in her own conversation.
    val directive by mission.nova.collectAsStateWithLifecycle()
    var novaThreadId by rememberSaveable { mutableStateOf<String?>(null) }
    fun openNova(threadId: String) {
        novaThreadId = threadId
        openThread(threadId)
    }
    val openThreadId = navBackStackEntry?.takeIf { currentRoute == Routes.THREAD }?.arguments?.getString("threadId")?.let(Uri::decode)
    val withNova = openThreadId != null && (openThreadId == novaThreadId || openThreadId == garden.map?.novaThreadId)
    val cue = directive?.takeIf { it.environmentId == garden.environmentId }?.let { NovaCue.of(it, garden.map, withNova) }
    // What isn't for this moment is gone: it must not turn up when the person next talks to her.
    LaunchedEffect(directive?.id) { directive?.let { if (cue == null) mission.dismissNova(it.id) } }

    Scaffold(
        containerColor = ZloTheme.colors.surfaceCanvas,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (selected != null) {
                ZloBottomBar(selected, tabs.keys.toList(), waiting = garden.map?.attention?.size ?: 0) { tab -> openTab(tabs.getValue(tab)) }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            NavHost(
                navController = navController,
                startDestination = initialStartDestination,
                // Navigation's default is a 700 ms cross-fade, which makes every tap feel
                // late. A short slide + fade lands the next screen within two frames' notice.
                enterTransition = { fadeIn(tween(NAV_IN_MS)) + slideInHorizontally(tween(NAV_IN_MS)) { it / 10 } },
                exitTransition = { fadeOut(tween(NAV_OUT_MS)) },
                popEnterTransition = { fadeIn(tween(NAV_IN_MS)) },
                popExitTransition = { fadeOut(tween(NAV_OUT_MS)) + slideOutHorizontally(tween(NAV_IN_MS)) { it / 10 } },
            ) {
                composable(Routes.CONNECT) {
                    ConnectScreen(
                        container = container,
                        initialDeepLinkUri = connectDeepLink,
                        startWithScanner = connectStartScanner,
                        onConnected = {
                            connectDeepLink = null
                            connectStartScanner = false
                            navController.navigate(Routes.HOME) {
                                popUpTo(Routes.CONNECT) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                        onClose = if (hasEnvironment) {
                            {
                                connectDeepLink = null
                                connectStartScanner = false
                                navController.popBackStack()
                            }
                        } else {
                            null
                        },
                    )
                }

                composable(Routes.HOME) {
                    if (classic) {
                        InboxHomeScreen(
                            container = container,
                            onOpenThread = ::openThread,
                            onOpenSearch = { navController.navigate(Routes.SEARCH) },
                            onOpenHostSwitcher = { showHostSwitcher = true },
                            onOpenMonitorSettings = { navController.navigate(Routes.MONITOR_SETTINGS) },
                            onNewThread = { start(it) },
                        )
                    } else {
                        GardenScreen(
                            container = container,
                            vm = mission,
                            onOpenHostSwitcher = { showHostSwitcher = true },
                            onOpenSearch = { navController.navigate(Routes.SEARCH) },
                            onOpenMonitorSettings = { navController.navigate(Routes.MONITOR_SETTINGS) },
                            onOpenThreads = { navController.navigate(Routes.THREADS) },
                            onOpenProfile = ::openPlanet,
                            onOpenProject = ::openProject,
                            onAskNova = ::openNova,
                            onStart = { start(null) },
                        )
                    }
                }

                composable(Routes.DESK) {
                    DeskScreen(
                        container = container,
                        vm = mission,
                        onOpenHostSwitcher = { showHostSwitcher = true },
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onOpenMonitorSettings = { navController.navigate(Routes.MONITOR_SETTINGS) },
                        onOpenThreads = { navController.navigate(Routes.THREADS) },
                        onOpenProfile = ::openPlanet,
                        onOpenProject = ::openProject,
                        onOpenThread = ::openThread,
                    )
                }

                composable(Routes.HISTORY) {
                    HistoryScreen(container, mission, null, null, ::openProject, ::openThread)
                }

                composable(
                    route = Routes.PROFILE_HISTORY,
                    arguments = listOf(navArgument("profileId") { type = NavType.StringType }),
                ) { entry ->
                    HistoryScreen(container, mission, Uri.decode(entry.arguments?.getString("profileId").orEmpty()),
                        { navController.popBackStack() }, ::openProject, ::openThread)
                }

                composable(
                    route = Routes.PLANET,
                    arguments = listOf(navArgument("profileId") { type = NavType.StringType }),
                ) { entry ->
                    ProfileGardenScreen(
                        vm = mission,
                        profileId = Uri.decode(entry.arguments?.getString("profileId").orEmpty()),
                        onBack = { navController.popBackStack() },
                        onOpenProject = ::openProject,
                        onAskNova = ::openNova,
                        onOpenHistory = { navController.navigate(Routes.profileHistory(it)) },
                        onOpenConversations = { navController.navigate(Routes.profileDetail(it)) },
                        onStart = { pid, words -> start(pid, words) },
                    )
                }

                composable(
                    route = Routes.PROJECT,
                    arguments = listOf(navArgument("projectId") { type = NavType.StringType }),
                ) { entry ->
                    ProjectScreen(
                        container = container,
                        vm = mission,
                        projectId = Uri.decode(entry.arguments?.getString("projectId").orEmpty()),
                        onBack = { navController.popBackStack() },
                        onOpenThread = ::openThread,
                        onAskNova = ::openNova,
                        onOpenProfile = ::openPlanet,
                        onOpenChanges = { inspectorThreadId = it },
                    )
                }

                composable(Routes.THREADS) {
                    InboxHomeScreen(
                        container = container,
                        onOpenThread = ::openThread,
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onOpenHostSwitcher = { showHostSwitcher = true },
                        onOpenMonitorSettings = { navController.navigate(Routes.MONITOR_SETTINGS) },
                        onNewThread = { start(it) },
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(Routes.PROFILES) {
                    ProfilesScreen(
                        container = container,
                        onOpenProfile = { pid -> navController.navigate(Routes.profileDetail(pid)) },
                        onOpenHostSwitcher = { showHostSwitcher = true },
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onNewThread = { pid -> start(pid) },
                    )
                }

                composable(Routes.COMPUTERS) {
                    ComputersScreen(
                        container = container,
                        onManageDevices = { navController.navigate(Routes.DEVICES) },
                        onOpenInbox = {
                            navController.navigate(Routes.HOME) {
                                popUpTo(Routes.HOME) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                    )
                }

                composable(
                    route = Routes.PROFILE_DETAIL,
                    arguments = listOf(navArgument("profileId") { type = NavType.StringType }),
                ) { entry ->
                    val profileId = Uri.decode(entry.arguments?.getString("profileId").orEmpty())
                    ProfileDetailScreen(
                        container = container,
                        profileId = profileId,
                        onBack = { navController.popBackStack() },
                        onOpenThread = { tid -> navController.navigate(Routes.thread(tid)) },
                        onNewThread = { pid -> start(pid) },
                    )
                }

                composable(Routes.SEARCH) {
                    SearchArchiveScreen(
                        container = container,
                        onBack = { navController.popBackStack() },
                        onOpenThread = { tid -> navController.navigate(Routes.thread(tid)) },
                    )
                }

                composable(
                    route = Routes.THREAD,
                    arguments = listOf(navArgument("threadId") { type = NavType.StringType }),
                ) { entry ->
                    val threadId = Uri.decode(entry.arguments?.getString("threadId").orEmpty())
                    ThreadScreen(
                        container = container,
                        threadId = threadId,
                        onBack = { navController.popBackStack() },
                        onOpenThread = { tid -> navController.navigate(Routes.thread(tid)) },
                        onOpenInspector = { tid -> inspectorThreadId = tid },
                        onOpenOnComputer = ::openOnComputer,
                        name = "Nova".takeIf { threadId == novaThreadId || threadId == garden.map?.novaThreadId },
                        onOpenDesk = if (classic) null else ({ openTab(Routes.DESK) }),
                    )
                }

                composable(Routes.DEVICES) {
                    DevicesScreen(
                        container = container,
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(Routes.MONITOR_SETTINGS) {
                    MonitorSettingsScreen(
                        container = container,
                        onBack = { navController.popBackStack() },
                        onOpenDevices = { navController.navigate(Routes.DEVICES) },
                    )
                }
            }
            directive?.let { heard ->
                if (cue != null) NovaBanner(
                    cue = cue,
                    directiveId = heard.id,
                    onStart = { start, actionId, done ->
                        mission.mission.confirmStart(heard.environmentId, start, actionId) { ok ->
                            if (ok) mission.dismissNova(heard.id)
                            done()
                        }
                    },
                    onGo = { way ->
                        mission.dismissNova(heard.id)
                        when (way) {
                            is NovaCue.Way.Profile -> openPlanet(way.profileId)
                            is NovaCue.Way.Project -> openProject(way.threadId)
                            is NovaCue.Way.Thread -> openThread(way.threadId)
                            is NovaCue.Way.History -> navController.navigate(way.profileId?.let(Routes::profileHistory) ?: Routes.HISTORY)
                            NovaCue.Way.Desk -> openTab(Routes.DESK)
                            NovaCue.Way.Computers -> openTab(Routes.COMPUTERS)
                        }
                    },
                    onDismiss = { mission.dismissNova(heard.id) },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp),
                )
            }
            threadMove?.takeIf { it !is ThreadMoveState.Arrived }?.let { move ->
                ThreadMoveBanner(
                    move = move,
                    onRetry = { container.repository.moveThread(move.threadId, move.title, move.toEnvironmentId) },
                    onDismiss = { container.repository.clearThreadMove() },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    if (showHostSwitcher) {
        HostSwitcherSheet(
            container = container,
            onDismiss = { showHostSwitcher = false },
            onAddHost = {
                showHostSwitcher = false
                connectStartScanner = false
                navController.navigate(Routes.CONNECT)
            },
            onScanQr = {
                showHostSwitcher = false
                connectDeepLink = null
                connectStartScanner = true
                navController.navigate(Routes.CONNECT)
            },
            onManageDevices = {
                showHostSwitcher = false
                navController.navigate(Routes.DEVICES)
            },
        )
    }

    if (showNewThreadSheet) {
        NewThreadBottomSheet(
            container = container,
            initialProfileId = newThreadProfileId,
            initialPrompt = newThreadWords,
            onDismiss = { showNewThreadSheet = false },
            onThreadCreated = { tid ->
                showNewThreadSheet = false
                navController.navigate(Routes.thread(tid))
            },
        )
    }

    val openInspectorId = inspectorThreadId
    if (openInspectorId != null) {
        ThreadInspectorSheet(
            container = container,
            threadId = openInspectorId,
            onDismiss = { inspectorThreadId = null },
            onOpenThread = { tid ->
                inspectorThreadId = null
                navController.navigate(Routes.thread(tid))
            },
        )
    }
}

private const val NAV_IN_MS = 160
private const val NAV_OUT_MS = 90
