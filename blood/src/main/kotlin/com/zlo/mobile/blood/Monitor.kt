package com.zlo.mobile.blood

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.zlo.mobile.R
import com.zlo.mobile.core.model.InboxListResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The background alerts a person turned on: it holds the one stream of hints open, reads the inbox when
 * something changed and tells of what now needs them, is done or stopped. It ends with the switch.
 */
class Monitor : Service() {
    private var scope: CoroutineScope? = null
    private val notes by lazy { Notes(this) }
    private var last: InboxListResponse? = null
    private var tag: String? = null
    private var said = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = Engine.of(this)
        if (intent?.action == STOP) {
            engine.scope.launch { engine.alerts.update { it.copy(backgroundMonitorEnabled = false) } }
            leave()
            return START_NOT_STICKY
        }
        // A service started for the foreground has to go there at once, even if it ends right after.
        notes.channels()
        val first = notes.ongoing("ZLO")
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ONGOING, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ONGOING, first)
        } catch (e: RuntimeException) {
            Log.w("ZLO", "The alerts could not start from the background", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!engine.alerts.preferences.value.backgroundMonitorEnabled) { leave(); return START_NOT_STICKY }
        if (scope == null) scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { it.watch(engine) }
        return START_STICKY
    }

    private fun CoroutineScope.watch(engine: Engine) {
        engine.wanted(watch = true)
        val due = Channel<Unit>(Channel.CONFLATED)
        due.trySend(Unit)
        launch { engine.alerts.preferences.first { !it.backgroundMonitorEnabled }; leave() }
        launch { engine.hints.collect { due.trySend(Unit) } }
        launch {
            var env = engine.store.activeEnvironmentId.value
            for (ignored in due) {
                val now = engine.store.activeEnvironmentId.value
                // What already waited on another computer is no news.
                if (now != env) { env = now; last = null; tag = null }
                engine.active.call { engine.api.inboxIfChanged(it.target, tag) }.getOrNull()?.let { read ->
                    tag = read.etag
                    NotificationDiffEngine.diff(last, read.inbox, engine.alerts.preferences.value).forEach(notes::tell)
                    last = read.inbox
                    val headline = NotificationDiffEngine.summarize(read.inbox).headline
                    if (headline != said) { said = headline; notes.manager.notify(ONGOING, notes.ongoing(headline)) }
                }
                // Many hints in a row are one read.
                delay(2_000)
            }
        }
    }

    private fun leave() {
        scope?.cancel()
        scope = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Android 15 lets such a service run six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) = leave()

    override fun onDestroy() {
        scope?.cancel()
        scope = null
        Engine.of(this).wanted(watch = false)
        super.onDestroy()
    }

    companion object {
        const val STOP = "com.zlo.mobile.STOP_ALERTS"
        const val ONGOING = 0x2105

        fun sync(context: Context, on: Boolean) {
            val i = Intent(context, Monitor::class.java)
            if (!on) context.stopService(i)
            else try { context.startForegroundService(i) } catch (e: RuntimeException) { Log.w("ZLO", "The alerts could not start", e) }
        }
    }
}

/** A tap opens the conversation; nothing can be approved from the lock screen, and it shows no names there. */
private class Notes(private val context: Context) {
    val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    fun channels() = manager.createNotificationChannels(
        listOf(
            NotificationChannel(NEEDS, "Approvals & Questions", NotificationManager.IMPORTANCE_HIGH).apply { description = "A conversation waits for your approval, answer or secret." },
            NotificationChannel(UPDATES, "Done & Stopped", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Work finished, failed or was interrupted." },
            NotificationChannel(LIVE, "Background connection", NotificationManager.IMPORTANCE_LOW).apply { description = "Shown while ZLO watches your inbox in the background."; setShowBadge(false) },
        ),
    )

    fun tell(e: NotifyEvent) {
        val id = e.threadId.hashCode() and 0x7FFFFFFF
        val (channel, title, text) = when (e) {
            is NotifyEvent.Resolved -> return manager.cancel(TAG, id)
            is NotifyEvent.NeedsInput -> Triple(NEEDS, "Needs you · ${e.title}", "${e.profileName} is waiting for an approval or answer.")
            is NotifyEvent.Done -> Triple(UPDATES, "Done · ${e.title}", "${e.profileName} finished its work.")
            is NotifyEvent.Failed -> Triple(UPDATES, "Stopped · ${e.title}", "${e.profileName} stopped with an error or was interrupted.")
        }
        val open = Intent(Intent.ACTION_VIEW, Uri.parse("zlo://thread/${Uri.encode(e.threadId)}")).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val hidden = Notification.Builder(context, channel).setSmallIcon(R.drawable.zlo_notify_ic_monitor).setContentTitle(if (channel == NEEDS) "Something needs you" else "Work has news").setContentText("Unlock to view").build()
        manager.notify(
            TAG, id,
            Notification.Builder(context, channel).setSmallIcon(R.drawable.zlo_notify_ic_monitor).setContentTitle(title).setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setOnlyAlertOnce(true).setGroup("zlo_threads")
                .setCategory(if (channel == NEEDS) Notification.CATEGORY_REMINDER else Notification.CATEGORY_STATUS)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(hidden)
                .setContentIntent(PendingIntent.getActivity(context, id, open, FLAGS)).build(),
        )
    }

    fun ongoing(headline: String): Notification {
        val stop = PendingIntent.getService(context, 1, Intent(context, Monitor::class.java).setAction(Monitor.STOP), FLAGS)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { PendingIntent.getActivity(context, 2, it, FLAGS) }
        return Notification.Builder(context, LIVE).setSmallIcon(R.drawable.zlo_notify_ic_monitor).setContentTitle(headline).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setCategory(Notification.CATEGORY_SERVICE).setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Stop", stop).build()).build()
    }

    private companion object {
        const val NEEDS = "zlo_needs_input"
        const val UPDATES = "zlo_thread_updates"
        const val LIVE = "zlo_monitor_service"
        const val TAG = "zlo_thread"
        const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}
