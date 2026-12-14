package com.zlo.mobile.feature.notify

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.zlo.mobile.core.model.AppContainer
import com.zlo.mobile.core.model.InboxListResponse
import com.zlo.mobile.core.model.InboxStreamEvent
import com.zlo.mobile.core.model.StreamStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Opt-in foreground service that holds only the lightweight inbox SSE stream, refetches `/inbox`
 * on change hints and turns status transitions into notifications via [NotificationDiffEngine].
 *
 * Runs only while `MonitorPreferences.backgroundMonitorEnabled` is true; stops itself (releasing
 * the SSE slot) as soon as the preference flips off or the user taps Stop.
 */
class ZloMonitorService : Service() {
    private var scope: CoroutineScope? = null
    private var monitorJob: Job? = null
    private lateinit var notifier: ZloNotifier

    private val snapshotLock = Mutex()
    private var lastSnapshot: InboxListResponse? = null
    private var linkDetail = "Connecting…"
    private var lastHeadline: String? = null
    private var lastDetail: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifier = ZloNotifier(this)
        ZloNotifier.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The Stop action arrives via startService() (notification PendingIntent), so it has no
        // startForeground() obligation and must work even if entering the foreground would fail.
        if (intent?.action == ACTION_STOP) {
            val container = ZloMonitorController.recoverContainer(application)
            if (container != null) {
                CoroutineScope(Dispatchers.Default).launch {
                    container.monitorPreferencesStore.update { it.copy(backgroundMonitorEnabled = false) }
                }
            }
            shutdown()
            return START_NOT_STICKY
        }

        // A service started with startForegroundService() must call startForeground() promptly,
        // even if it is about to stop again.
        if (!enterForeground()) return START_NOT_STICKY

        val container = ZloMonitorController.container ?: ZloMonitorController.recoverContainer(application)
        if (container == null || !container.monitorPreferencesStore.preferences.value.backgroundMonitorEnabled) {
            shutdown()
            return START_NOT_STICKY
        }
        if (monitorJob?.isActive != true) {
            val serviceScope = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope = it }
            monitorJob = serviceScope.launch { runMonitor(container) }
        }
        return START_STICKY
    }

    private fun enterForeground(): Boolean {
        val notification = notifier.buildMonitorNotification(lastHeadline ?: "ZLO Monitor", linkDetail)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        return try {
            ServiceCompat.startForeground(this, ZloNotifier.MONITOR_NOTIFICATION_ID, notification, type)
            true
        } catch (e: RuntimeException) {
            // e.g. ForegroundServiceStartNotAllowedException when started from the background.
            Log.w(TAG, "Unable to enter foreground; stopping monitor", e)
            stopSelf()
            false
        }
    }

    private suspend fun runMonitor(container: AppContainer) = coroutineScope {
        val repository = container.repository
        val prefsStore = container.monitorPreferencesStore
        val refreshRequests = Channel<Unit>(Channel.CONFLATED)

        // Stop as soon as the user turns the monitor off from anywhere.
        launch {
            prefsStore.preferences.first { !it.backgroundMonitorEnabled }
            shutdown()
        }

        // Reset notification baseline whenever the active ZLO host changes so switching
        // environments never bursts alerts for already-waiting threads on the new host.
        launch {
            var previousEnv = container.connectionStore.activeEnvironmentId.value
            container.connectionStore.activeEnvironmentId.collect { envId ->
                if (envId != previousEnv) {
                    previousEnv = envId
                    snapshotLock.withLock { lastSnapshot = null }
                }
            }
        }

        // Every inbox snapshot the app sees (ours or the foreground UI's) feeds the diff engine,
        // once the initial cached or network snapshot is actually loaded.
        launch {
            repository.inboxState.collect { snap ->
                if (repository.cachedInboxLoaded.value || snap.rows.isNotEmpty() || snap.profiles.isNotEmpty()) {
                    onSnapshot(snap, container)
                }
            }
        }

        // Coalesce bursts of change hints into at most one /inbox fetch per second.
        launch {
            for (ignored in refreshRequests) {
                repository.refreshInbox().onSuccess { onSnapshot(it, container) }
                delay(1_000)
            }
        }

        refreshRequests.trySend(Unit)
        while (isActive) {
            try {
                repository.observeInboxEvents().collect { event ->
                    when (event) {
                        is InboxStreamEvent.Changed -> refreshRequests.trySend(Unit)
                        is InboxStreamEvent.StatusChanged -> {
                            linkDetail = when (event.status) {
                                StreamStatus.CONNECTING -> "Connecting…"
                                StreamStatus.LIVE -> "Live · watching your threads"
                                StreamStatus.RECONNECTING -> "Reconnecting…"
                                StreamStatus.POLLING_FALLBACK -> "Polling · stream busy"
                                StreamStatus.CLOSED -> "Disconnected"
                            }
                            // The inbox stream has no replay: refetch on every (re)connect.
                            if (event.status == StreamStatus.LIVE) refreshRequests.trySend(Unit)
                            refreshOngoing()
                        }
                        InboxStreamEvent.Unsupported -> linkDetail = "Polling · live stream unavailable"
                        is InboxStreamEvent.Closed -> linkDetail = "Reconnecting…"
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Inbox stream failed", e)
                linkDetail = "Reconnecting…"
            }
            // Stream ended (closed, unsupported or errored). Poll gently before retrying it.
            if (linkDetail.startsWith("Live")) linkDetail = "Reconnecting…"
            refreshOngoing()
            repeat(FALLBACK_POLLS) {
                delay(FALLBACK_POLL_MS)
                refreshRequests.trySend(Unit)
            }
        }
    }

    private suspend fun onSnapshot(snapshot: InboxListResponse, container: AppContainer) {
        val events = snapshotLock.withLock {
            val prefs = container.monitorPreferencesStore.preferences.value
            val events = NotificationDiffEngine.diff(lastSnapshot, snapshot, prefs)
            lastSnapshot = snapshot
            events
        }
        events.forEach(notifier::post)
        refreshOngoing()
    }

    private fun refreshOngoing() {
        val headline = lastSnapshot?.let { NotificationDiffEngine.summarize(it).headline } ?: "ZLO Monitor"
        if (headline == lastHeadline && linkDetail == lastDetail) return
        lastHeadline = headline
        lastDetail = linkDetail
        notifier.updateMonitor(notifier.buildMonitorNotification(headline, linkDetail))
    }

    private fun shutdown() {
        monitorJob?.cancel()
        monitorJob = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ caps dataSync foreground services at ~6h per day; bow out cleanly.
        shutdown()
    }

    override fun onDestroy() {
        scope?.cancel()
        scope = null
        // Release the inbox SSE slot unless the app UI is still in the foreground using it.
        ZloMonitorController.container?.let { container ->
            if (!ZloMonitorController.isAppInForeground()) container.repository.stopAllStreams()
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.zlo.mobile.feature.notify.action.STOP_MONITOR"
        private const val TAG = "ZloMonitorService"
        private const val FALLBACK_POLLS = 4
        private const val FALLBACK_POLL_MS = 30_000L
    }
}
