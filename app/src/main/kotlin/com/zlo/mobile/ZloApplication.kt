package com.zlo.mobile

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.net.ZloNetContainerFactory
import com.zlo.mobile.feature.notify.ZloMonitorController

class ZloApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = ZloNetContainerFactory.create(this)
        ZloMonitorController.initializeChannels(this)

        // Strict SSE lifecycle discipline: release streams when app backgrounds
        // unless the opt-in foreground monitor service is active.
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) {
                    val monitorOn = container.monitorPreferencesStore.preferences.value.backgroundMonitorEnabled
                    if (!monitorOn) {
                        container.repository.stopAllStreams()
                    }
                }
            },
        )
    }
}
