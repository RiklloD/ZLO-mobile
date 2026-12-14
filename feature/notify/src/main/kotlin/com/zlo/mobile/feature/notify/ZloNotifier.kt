package com.zlo.mobile.feature.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

internal object ZloChannels {
    const val NEEDS_INPUT = "zlo_needs_input"
    const val THREAD_UPDATES = "zlo_thread_updates"
    const val MONITOR_SERVICE = "zlo_monitor_service"
}

/**
 * Posts ZLO notifications. Every tap target is a plain `zlo://thread/<id>` VIEW intent into the
 * app's own activity; there are deliberately no Approve/Decline actions, so nothing can be
 * mutated from the lock screen without unlocking and opening the thread.
 */
internal class ZloNotifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun canPost(): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission") // Guarded by canPost().
    fun post(event: NotifyEvent) {
        val id = threadNotificationId(event.threadId)
        if (event is NotifyEvent.Resolved) {
            manager.cancel(TAG_THREAD, id)
            return
        }
        if (!canPost()) return
        manager.notify(TAG_THREAD, id, build(event))
    }

    private fun build(event: NotifyEvent): Notification {
        val (channel, title, text, publicText) = when (event) {
            is NotifyEvent.NeedsInput -> Quad(
                ZloChannels.NEEDS_INPUT,
                "Needs you · ${event.title}",
                "${event.profileName} is waiting for an approval or answer.",
                "A ZLO thread needs your input",
            )
            is NotifyEvent.Done -> Quad(
                ZloChannels.THREAD_UPDATES,
                "Done · ${event.title}",
                "${event.profileName} finished its run.",
                "A ZLO thread finished",
            )
            is NotifyEvent.Failed -> Quad(
                ZloChannels.THREAD_UPDATES,
                "Failed · ${event.title}",
                "${event.profileName} stopped with an error or was interrupted.",
                "A ZLO thread failed",
            )
            is NotifyEvent.Resolved -> error("Resolved events are cancellations")
        }
        val tap = threadPendingIntent(event.threadId)
        // Redacted copy shown on a secure lock screen: no titles or profile names leak.
        val publicVersion = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.zlo_notify_ic_monitor)
            .setContentTitle(publicText)
            .setContentText("Unlock to view")
            .build()
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.zlo_notify_ic_monitor)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(
                if (event is NotifyEvent.NeedsInput) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS,
            )
            .setPriority(
                if (event is NotifyEvent.NeedsInput) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT,
            )
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setGroup(GROUP_THREADS)
            .build()
    }

    fun buildMonitorNotification(headline: String, detail: String): Notification {
        val stopIntent = PendingIntent.getService(
            context,
            REQUEST_STOP,
            Intent(context, ZloMonitorService::class.java).setAction(ZloMonitorService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val openApp = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(
                context,
                REQUEST_OPEN_APP,
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        return NotificationCompat.Builder(context, ZloChannels.MONITOR_SERVICE)
            .setSmallIcon(R.drawable.zlo_notify_ic_monitor)
            .setContentTitle(headline)
            .setContentText(detail)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun updateMonitor(notification: Notification) {
        if (canPost()) manager.notify(MONITOR_NOTIFICATION_ID, notification)
    }

    private fun threadPendingIntent(threadId: String): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("zlo://thread/$threadId"))
            .setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            threadNotificationId(threadId),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private data class Quad(val channel: String, val title: String, val text: String, val publicText: String)

    companion object {
        const val MONITOR_NOTIFICATION_ID = 0x2105
        private const val TAG_THREAD = "zlo_thread"
        private const val GROUP_THREADS = "zlo_threads"
        private const val REQUEST_STOP = 0x5701
        private const val REQUEST_OPEN_APP = 0x5702

        /** One notification slot per thread, so Done replaces a pending Needs-input alert. */
        fun threadNotificationId(threadId: String): Int = threadId.hashCode() and 0x7FFFFFFF

        fun createChannels(context: Context) {
            val channels = listOf(
                NotificationChannelCompat.Builder(ZloChannels.NEEDS_INPUT, NotificationManagerCompat.IMPORTANCE_HIGH)
                    .setName("Approvals & Questions")
                    .setDescription("A thread is blocked waiting for your approval, answer or secret.")
                    .setVibrationEnabled(true)
                    .build(),
                NotificationChannelCompat.Builder(ZloChannels.THREAD_UPDATES, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName("Thread Completions & Errors")
                    .setDescription("A thread finished, failed or was interrupted.")
                    .build(),
                NotificationChannelCompat.Builder(ZloChannels.MONITOR_SERVICE, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName("Background Live Monitor")
                    .setDescription("Ongoing notification while ZLO watches your inbox in the background.")
                    .setShowBadge(false)
                    .build(),
            )
            NotificationManagerCompat.from(context).createNotificationChannelsCompat(channels)
        }
    }
}
