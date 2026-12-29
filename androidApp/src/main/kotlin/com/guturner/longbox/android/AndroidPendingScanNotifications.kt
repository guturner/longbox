package com.guturner.longbox.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import com.guturner.longbox.ui.AppGraph
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The pending scans notification (FEAT-39) as Android shows it. Only Android API calls live here, as device-only
 * glue; what to show and when is decided in [PendingScansNotifier] and [pendingScanNotice], which are unit tested.
 */
internal class AndroidPendingScanNotifications(private val context: Context) : PendingScanNotifications {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    override val areEnabled: Boolean get() = notifications.areNotificationsEnabled()

    override fun createChannel() {
        // DEFAULT importance so the icon shows in the status bar, but silent: it updates as scans move along.
        val channel = NotificationChannel(CHANNEL_ID, "Pending scans", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Scans still uploading, being looked up, or not found in the catalog"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        notifications.createNotificationChannel(channel)
    }

    override fun post(notice: PendingScanNotice) {
        notifications.notify(NOTIFICATION_ID, build(notice))
    }

    override fun cancel() {
        notifications.cancel(NOTIFICATION_ID)
    }

    private fun build(notice: PendingScanNotice): Notification {
        val icon = Icon.createWithResource(context, R.drawable.ic_stat_pending_scans)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setOngoing(notice.ongoing)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(open)
            .apply {
                if (notice.showRemoveAll) {
                    val removeAll = PendingIntent.getBroadcast(
                        context,
                        0,
                        Intent(context, RemoveFailedScansReceiver::class.java),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    addAction(Notification.Action.Builder(icon, "Remove All", removeAll).build())
                }
            }
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "pending-scans"
        const val NOTIFICATION_ID = 39
    }
}

/** The notification's Remove All: removes every scan the catalog couldn't find. The notification follows on its own. */
class RemoveFailedScansReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val app = context.applicationContext as LongboxApplication
        val pending = goAsync()
        app.appScope.launch {
            try {
                // The broadcast may have started the app, which then has yet to open.
                app.device.state.filterIsInstance<AppGraph.OnDevice.State.Connected>().first().graph.removeFailedLookups()
            } finally {
                pending.finish()
            }
        }
    }
}
