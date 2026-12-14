package com.zlo.mobile

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.ui.theme.ZloTheme
import com.zlo.mobile.feature.connect.ComputersScreen
import com.zlo.mobile.feature.connect.ConnectScreen
import com.zlo.mobile.feature.connect.DevicesScreen
import com.zlo.mobile.feature.connect.HostSwitcherSheet
import com.zlo.mobile.feature.inbox.InboxHomeScreen
import com.zlo.mobile.feature.inbox.NewThreadBottomSheet
import com.zlo.mobile.feature.inbox.ProfileDetailScreen
import com.zlo.mobile.feature.inbox.ProfilesScreen
import com.zlo.mobile.feature.inbox.SearchArchiveScreen
import com.zlo.mobile.feature.inspector.ThreadInspectorSheet
import com.zlo.mobile.feature.notify.MonitorSettingsScreen
import com.zlo.mobile.feature.thread.ThreadScreen

private object Routes {
    const val CONNECT = "connect"
    const val INBOX = "inbox"
    const val PROFILES = "profiles"
    const val COMPUTERS = "computers"
    const val PROFILE_DETAIL = "profile/{profileId}"
    const val SEARCH = "search"
    const val THREAD = "thread/{threadId}"
    const val DEVICES = "devices"
    const val MONITOR_SETTINGS = "monitor_settings"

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
        if (container.connectionStore.environments.value.isNotEmpty()) Routes.INBOX else Routes.CONNECT
    }

    var showHostSwitcher by remember { mutableStateOf(false) }
    var newThreadProfileId by remember { mutableStateOf<String?>(null) }
    var showNewThreadSheet by remember { mutableStateOf(false) }
    var inspectorThreadId by remember { mutableStateOf<String?>(null) }
    var connectDeepLink by remember { mutableStateOf<String?>(null) }
    var connectStartScanner by remember { mutableStateOf(false) }

    // If the user removes their last saved ZLO host, cleanly return to Connect.
    LaunchedEffect(hasEnvironment) {
        if (!hasEnvironment) {
            showHostSwitcher = false
            showNewThreadSheet = false
            inspectorThreadId = null
            if (navController.currentDestination?.route != Routes.CONNECT) {
                navController.navigate(Routes.CONNECT) {
                    popUpTo(0) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(deepLinkUri, hasEnvironment) {
        val raw = deepLinkUri ?: return@LaunchedEffect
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
    val showBottomBar =
        currentRoute == Routes.INBOX || currentRoute == Routes.PROFILES || currentRoute == Routes.COMPUTERS

    Scaffold(
        containerColor = ZloTheme.colors.surfaceCanvas,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = ZloTheme.colors.surfaceCard,
                ) {
                    NavigationBarItem(
                        selected = currentRoute == Routes.INBOX,
                        onClick = {
                            navController.navigate(Routes.INBOX) {
                                popUpTo(Routes.INBOX) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = if (currentRoute == Routes.INBOX) {
                                    Icons.Rounded.Inbox
                                } else {
                                    Icons.Outlined.Inbox
                                },
                                contentDescription = "Inbox",
                            )
                        },
                        label = { Text("Inbox") },
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.PROFILES,
                        onClick = {
                            navController.navigate(Routes.PROFILES) {
                                popUpTo(Routes.INBOX) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = if (currentRoute == Routes.PROFILES) {
                                    Icons.Rounded.Folder
                                } else {
                                    Icons.Outlined.Folder
                                },
                                contentDescription = "Profiles",
                            )
                        },
                        label = { Text("Profiles") },
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.COMPUTERS,
                        onClick = {
                            navController.navigate(Routes.COMPUTERS) {
                                popUpTo(Routes.INBOX) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = if (currentRoute == Routes.COMPUTERS) {
                                    Icons.Rounded.Computer
                                } else {
                                    Icons.Outlined.Computer
                                },
                                contentDescription = "Computers",
                            )
                        },
                        label = { Text("Computers") },
                    )
                }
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
            ) {
                composable(Routes.CONNECT) {
                    ConnectScreen(
                        container = container,
                        initialDeepLinkUri = connectDeepLink,
                        startWithScanner = connectStartScanner,
                        onConnected = {
                            connectDeepLink = null
                            connectStartScanner = false
                            navController.navigate(Routes.INBOX) {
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

                composable(Routes.INBOX) {
                    InboxHomeScreen(
                        container = container,
                        onOpenThread = { tid -> navController.navigate(Routes.thread(tid)) },
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onOpenHostSwitcher = { showHostSwitcher = true },
                        onOpenMonitorSettings = { navController.navigate(Routes.MONITOR_SETTINGS) },
                        onNewThread = { pid ->
                            newThreadProfileId = pid
                            showNewThreadSheet = true
                        },
                    )
                }

                composable(Routes.PROFILES) {
                    ProfilesScreen(
                        container = container,
                        onOpenProfile = { pid -> navController.navigate(Routes.profileDetail(pid)) },
                        onOpenHostSwitcher = { showHostSwitcher = true },
                        onOpenSearch = { navController.navigate(Routes.SEARCH) },
                        onNewThread = { pid ->
                            newThreadProfileId = pid
                            showNewThreadSheet = true
                        },
                    )
                }

                composable(Routes.COMPUTERS) {
                    ComputersScreen(
                        container = container,
                        onEnterAddress = {
                            connectDeepLink = null
                            connectStartScanner = false
                            navController.navigate(Routes.CONNECT)
                        },
                        onManageDevices = { navController.navigate(Routes.DEVICES) },
                        onOpenInbox = {
                            navController.navigate(Routes.INBOX) {
                                popUpTo(Routes.INBOX) { inclusive = true }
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
                        onNewThread = { pid ->
                            newThreadProfileId = pid
                            showNewThreadSheet = true
                        },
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
