package com.zlo.mobile.feature.notify

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.MonitorPreferences
import com.zlo.mobile.core.ui.theme.ZloTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MonitorSettingsContent(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenDevices: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val store = container.monitorPreferencesStore
    val prefs by store.preferences.collectAsStateWithLifecycle()

    // Re-read system state (permission, battery exemption) whenever we come back from Settings.
    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    val notificationsAllowed = remember(resumeTick) { notificationsAllowed(context) }
    val batteryExempt = remember(resumeTick) { isIgnoringBatteryOptimizations(context) }

    // Make sure the service matches the persisted preference (e.g. after a process restart).
    LaunchedEffect(Unit) {
        ZloMonitorController.syncMonitorService(context, container, store.preferences.value.backgroundMonitorEnabled)
    }

    fun setMonitor(enabled: Boolean) {
        scope.launch {
            store.update { it.copy(backgroundMonitorEnabled = enabled) }
            ZloMonitorController.syncMonitorService(context, container, enabled)
        }
    }

    fun updatePrefs(transform: (MonitorPreferences) -> MonitorPreferences) {
        scope.launch { store.update(transform) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        resumeTick++
        if (granted) {
            setMonitor(true)
        } else {
            scope.launch {
                snackbar.showSnackbar("Notifications are blocked, so the monitor can't alert you. Allow them in Settings.")
            }
        }
    }

    fun onMasterToggle(enable: Boolean) {
        if (!enable) {
            setMonitor(false)
            return
        }
        val needsRuntimePermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsRuntimePermission) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            setMonitor(true)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Monitoring & Notifications") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ZloTheme.colors.surfaceCanvas),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = ZloTheme.colors.surfaceCanvas,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsCard {
                ToggleRow(
                    icon = Icons.Filled.Sensors,
                    title = "Background Live Monitor",
                    subtitle = "Keeps one lightweight inbox connection open so you hear when threads need you, " +
                        "finish or fail — even with the app closed. Shows a small ongoing notification.",
                    checked = prefs.backgroundMonitorEnabled,
                    onCheckedChange = ::onMasterToggle,
                )
            }

            if (!notificationsAllowed) {
                NotificationsBlockedCard(onOpenSettings = { openAppNotificationSettings(context) })
            }

            SectionTitle("Notify me when")
            SettingsCard {
                val dim = !prefs.backgroundMonitorEnabled
                ToggleRow(
                    title = "Needs Input / Approvals",
                    subtitle = "A thread is waiting for an approval, answer or secret. High priority.",
                    checked = prefs.notifyNeedsInput,
                    dimmed = dim,
                    onCheckedChange = { v -> updatePrefs { it.copy(notifyNeedsInput = v) } },
                )
                ToggleRow(
                    title = "Thread Completed",
                    subtitle = "A running thread finished its work.",
                    checked = prefs.notifyDone,
                    dimmed = dim,
                    onCheckedChange = { v -> updatePrefs { it.copy(notifyDone = v) } },
                )
                ToggleRow(
                    title = "Thread Failed / Interrupted",
                    subtitle = "A run errored out or was interrupted.",
                    checked = prefs.notifyFailed,
                    dimmed = dim,
                    onCheckedChange = { v -> updatePrefs { it.copy(notifyFailed = v) } },
                )
                if (dim) {
                    Text(
                        text = "These apply while the Background Live Monitor is on.",
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = ZloTheme.colors.textTertiary,
                    )
                }
            }

            SectionTitle("Reliability")
            BatteryCard(
                exempt = batteryExempt,
                onOpenBatterySettings = { openBatteryOptimizationSettings(context) },
                onOpenAppInfo = { openAppDetails(context) },
            )

            SectionTitle("Devices")
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenDevices)
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Devices, null, tint = ZloTheme.colors.textSecondary)
                    Spacer(Modifier.size(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Manage Paired Devices", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "See and revoke phones and browsers paired with this ZLO host.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ZloTheme.colors.textSecondary,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = ZloTheme.colors.textTertiary)
                }
            }

            Text(
                text = "Notifications only open the thread. Approvals and other actions always happen inside " +
                    "the unlocked app, never from the lock screen.",
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = ZloTheme.colors.textTertiary,
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = ZloTheme.colors.textTertiary,
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(0.5.dp, ZloTheme.colors.hairline, shape),
        shape = shape,
        color = ZloTheme.colors.surfaceCard,
    ) {
        Column(content = content)
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    dimmed: Boolean = false,
) {
    val colors = ZloTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (checked) MaterialTheme.colorScheme.primary else colors.textSecondary)
            Spacer(Modifier.size(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (dimmed) colors.textSecondary else colors.textPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        }
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun NotificationsBlockedCard(onOpenSettings: () -> Unit) {
    val colors = ZloTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colors.statusFailed.copy(alpha = 0.4f), shape),
        shape = shape,
        color = colors.statusFailedBg,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.NotificationsOff, null, tint = colors.statusFailed)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Notifications are off for ZLO", style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                Text(
                    "Alerts can't be shown until you allow them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            TextButton(onClick = onOpenSettings) { Text("Allow") }
        }
    }
}

@Composable
private fun BatteryCard(
    exempt: Boolean,
    onOpenBatterySettings: () -> Unit,
    onOpenAppInfo: () -> Unit,
) {
    val colors = ZloTheme.colors
    SettingsCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (exempt) Icons.Filled.CheckCircle else Icons.Filled.BatteryAlert,
                    null,
                    tint = if (exempt) colors.statusDone else colors.statusNeedsInput,
                )
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Battery & HyperOS reliability", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (exempt) "ZLO is exempt from battery optimization." else "ZLO is battery-optimized and may be stopped.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (exempt) colors.statusDone else colors.statusNeedsInput,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Xiaomi HyperOS (and Android's own battery saver) aggressively kills background services, " +
                    "even ones showing a notification. To keep the monitor alive on your Xiaomi:",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(6.dp))
            listOf(
                "Battery saver → No restrictions for ZLO",
                "Autostart → On (App info → Autostart)",
                "Lock ZLO in Recents (swipe down on its card)",
            ).forEachIndexed { i, step ->
                Text(
                    "${i + 1}. $step",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(vertical = 1.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = onOpenBatterySettings, modifier = Modifier.fillMaxWidth()) {
                Text("Open Battery Optimization Settings")
            }
            OutlinedButton(onClick = onOpenAppInfo, modifier = Modifier.fillMaxWidth()) {
                Text("Open App Info (Autostart, Battery saver)")
            }
        }
    }
}

private fun notificationsAllowed(context: Context): Boolean {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun Context.tryStart(vararg intents: Intent): Boolean {
    for (intent in intents) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (_: ActivityNotFoundException) {
            // Try the next fallback; OEM skins (HyperOS) sometimes hide standard screens.
        } catch (_: SecurityException) {
        }
    }
    return false
}

private fun appDetailsIntent(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

private fun openBatteryOptimizationSettings(context: Context) {
    context.tryStart(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appDetailsIntent(context))
}

private fun openAppDetails(context: Context) {
    context.tryStart(appDetailsIntent(context))
}

private fun openAppNotificationSettings(context: Context) {
    context.tryStart(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        appDetailsIntent(context),
    )
}
