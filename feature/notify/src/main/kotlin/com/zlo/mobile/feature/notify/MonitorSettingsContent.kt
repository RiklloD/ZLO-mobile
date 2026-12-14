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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.MonitorPreferences
import com.zlo.mobile.core.ui.components.ZloSectionHeader
import com.zlo.mobile.core.ui.components.ZloTextButton
import com.zlo.mobile.core.ui.components.ZloTopBar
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
                snackbar.showSnackbar("Allow notifications in Android settings to get alerts.")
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

    val colors = ZloTheme.colors
    Scaffold(
        topBar = { ZloTopBar("Notifications", onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = colors.surfaceCanvas,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)) {
            ToggleRow("Background alerts", prefs.backgroundMonitorEnabled, ::onMasterToggle,
                "Keep ZLO connected with an ongoing notification so you get alerts when the app is closed.")
            if (!notificationsAllowed) {
                Row(Modifier.fillMaxWidth().clickable { openAppNotificationSettings(context) }
                    .heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Android is blocking alerts.", Modifier.weight(1f),
                        color = colors.statusNeedsInput, style = MaterialTheme.typography.bodyMedium)
                    Text("Open settings", style = MaterialTheme.typography.labelLarge)
                }
            }
            if (prefs.backgroundMonitorEnabled) {
                HorizontalDivider(Modifier.padding(vertical = 16.dp), color = colors.hairline)
                ZloSectionHeader("Notify me when a thread")
                ToggleRow("Needs my input", prefs.notifyNeedsInput, { v -> updatePrefs { it.copy(notifyNeedsInput = v) } })
                ToggleRow("Finishes", prefs.notifyDone, { v -> updatePrefs { it.copy(notifyDone = v) } })
                ToggleRow("Fails or stops unexpectedly", prefs.notifyFailed, { v -> updatePrefs { it.copy(notifyFailed = v) } })
                if (notificationsAllowed) BatteryHelp(context, batteryExempt)
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp), color = colors.hairline)
            Row(Modifier.fillMaxWidth().clickable(onClick = onOpenDevices).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Devices, null, tint = colors.textSecondary)
                Text("Paired devices", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.textSecondary)
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, detail: String? = null) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = if (detail == null) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium)
            if (detail != null) Text(detail, Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = ZloTheme.colors.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun BatteryHelp(context: Context, exempt: Boolean) {
    val xiaomi = listOf(Build.MANUFACTURER, Build.BRAND).any { it.lowercase() in setOf("xiaomi", "redmi", "poco") }
    if (exempt && !xiaomi) return
    var expanded by remember { mutableStateOf(false) }
    val colors = ZloTheme.colors
    HorizontalDivider(Modifier.padding(vertical = 16.dp), color = colors.hairline)
    Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("Missing alerts?", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (expanded) "Hide steps" else "Show steps")
    }
    if (expanded) {
        if (!exempt) {
            Text("Allow ZLO to run without battery restrictions.", style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary)
            ZloTextButton("Battery settings", { openBatteryOptimizationSettings(context) })
        }
        if (xiaomi) {
            Text("In App info, allow autostart and set Battery saver to No restrictions. Then lock ZLO in Recents.",
                style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
        }
        ZloTextButton("App info", { openAppDetails(context) })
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
