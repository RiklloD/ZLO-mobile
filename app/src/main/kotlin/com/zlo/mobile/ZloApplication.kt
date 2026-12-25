package com.zlo.mobile

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
        registerActivityLifecycleCallbacks(Front())
    }

    /**
     * Streams run while the app is in front. They are let go of a moment after it is left (a turn of
     * the phone is not leaving), unless the background monitor the person turned on needs them.
     */
    private inner class Front : ActivityLifecycleCallbacks {
        private val main = Handler(Looper.getMainLooper())
        private var started = 0
        private val left = Runnable {
            if (!container.monitorPreferencesStore.preferences.value.backgroundMonitorEnabled) container.repository.stopAllStreams()
        }

        override fun onActivityStarted(activity: Activity) {
            if (started++ > 0) return
            main.removeCallbacks(left)
            container.repository.resumeStreams()
        }

        override fun onActivityStopped(activity: Activity) {
            if (--started == 0) main.postDelayed(left, 700)
        }

        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
