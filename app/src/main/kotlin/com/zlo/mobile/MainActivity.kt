package com.zlo.mobile

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.zlo.mobile.core.ui.theme.ZloMobileTheme
import com.zlo.mobile.feature.notify.ZloMonitorController

class MainActivity : ComponentActivity() {
    private val pendingDeepLink = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) {
            pendingDeepLink.value = extractDeepLink(intent)
        }
        val container = (application as ZloApplication).container

        setContent {
            ZloMobileTheme {
                ZloAppRoot(
                    container = container,
                    deepLinkUri = pendingDeepLink.value,
                    onConsumeDeepLink = { pendingDeepLink.value = null },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val container = (application as ZloApplication).container
        val enabled = container.monitorPreferencesStore.preferences.value.backgroundMonitorEnabled
        ZloMonitorController.syncMonitorService(this, container, enabled)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink.value = extractDeepLink(intent)
    }

    private fun extractDeepLink(intent: Intent?): String? {
        val threadId = intent?.getStringExtra(EXTRA_THREAD_ID)
        if (!threadId.isNullOrBlank()) {
            return "zlo://thread/$threadId"
        }
        return intent?.dataString
    }

    companion object {
        const val EXTRA_THREAD_ID = "extra_thread_id"
    }
}
