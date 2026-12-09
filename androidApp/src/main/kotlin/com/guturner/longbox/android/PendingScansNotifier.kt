package com.guturner.longbox.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import com.guturner.longbox.domain.collecting.entities.PendingScanSummary
import com.guturner.longbox.domain.collecting.usecases.ObservePendingScansUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Shows a status bar icon while scans are waiting (FEAT-39): how many are saved offline, still processing, or
 * not found in the catalog, with Remove All for the last. Follows the collection for as long as the process lives.
 */
internal class PendingScansNotifier(
    private val context: Context,
    private val observePendingScans: ObservePendingScansUseCase,
) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    @Volatile private var latest: PendingScanSummary? = null

    fun start(scope: CoroutineScope) {
        // DEFAULT importance so the icon shows in the status bar, but silent: it updates as scans move along.
        val channel = NotificationChannel(CHANNEL_ID, "Pending scans", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Scans still uploading, being looked up, or not found in the catalog"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        notifications.createNotificationChannel(channel)
        scope.launch {
            observePendingScans().collect { summary ->
                latest = summary
                show(summary)
            }
        }
    }

    /** Shows the latest summary again, e.g. once the user has just allowed notifications. */
    fun refresh() {
        latest?.let(::show)
    }

    private fun show(summary: PendingScanSummary) {
        val notice = pendingScanNotice(summary)
        if (notice == null) {
            notifications.cancel(NOTIFICATION_ID)
            return
        }
        // Without the POST_NOTIFICATIONS grant (Android 13+) there's nothing to post to.
        if (!notifications.areNotificationsEnabled()) return
        notifications.notify(NOTIFICATION_ID, build(notice))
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
                app.graph.removeFailedLookups()
            } finally {
                pending.finish()
            }
        }
    }
}
