package com.zlo.mobile.feature.notify

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import com.zlo.mobile.core.model.AppContainer

object ZloMonitorController {
    private const val TAG = "ZloMonitorController"

    /**
     * Process-wide container handed over by the app, so this module never depends on `:app`.
     * Read by [ZloMonitorService].
     */
    @Volatile
    internal var container: AppContainer? = null
        private set

    fun initializeChannels(context: Context) {
        ZloNotifier.createChannels(context.applicationContext)
    }

    /**
     * Starts or stops the opt-in [ZloMonitorService]. Call with the persisted
     * `MonitorPreferences.backgroundMonitorEnabled` value (e.g. on app start and when toggled).
     */
    fun syncMonitorService(context: Context, container: AppContainer, enabled: Boolean) {
        this.container = container
        val app = context.applicationContext
        val intent = Intent(app, ZloMonitorService::class.java)
        if (enabled) {
            try {
                ContextCompat.startForegroundService(app, intent)
            } catch (e: RuntimeException) {
                // Android 12+ forbids starting foreground services from the background
                // (ForegroundServiceStartNotAllowedException). The next foreground sync retries.
                Log.w(TAG, "Could not start ZLO monitor service", e)
            }
        } else {
            app.stopService(intent)
        }
    }

    /**
     * After the system restarts a sticky service in a fresh process, nobody has called
     * [syncMonitorService] yet. The app's Application exposes `getContainer()`; pick it up
     * reflectively so we don't need a compile-time dependency on `:app`.
     */
    internal fun recoverContainer(application: Application): AppContainer? {
        container?.let { return it }
        val recovered = runCatching {
            application.javaClass.getMethod("getContainer").invoke(application) as? AppContainer
        }.getOrNull()
        if (recovered != null) container = recovered
        return recovered
    }

    internal fun isAppInForeground(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }
}

@Composable
fun MonitorSettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenDevices: () -> Unit,
) {
    MonitorSettingsContent(container = container, onBack = onBack, onOpenDevices = onOpenDevices)
}
