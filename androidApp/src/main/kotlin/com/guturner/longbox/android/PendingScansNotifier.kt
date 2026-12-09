package com.guturner.longbox.android

import com.guturner.longbox.domain.collecting.entities.PendingScanSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Where the pending scans notification goes: the Android notification system in the app, a recorder in tests. */
internal interface PendingScanNotifications {
    /** False until the user allows notifications (Android 13+), or after they turn them off. */
    val areEnabled: Boolean

    /** Sets up the notification's channel; safe to call again. */
    fun createChannel()

    /** Shows [notice], replacing what was shown. */
    fun post(notice: PendingScanNotice)

    /** Takes the notification away. */
    fun cancel()
}

/**
 * Shows a status bar icon while scans are waiting (FEAT-39): how many are saved offline, still processing, or
 * not found in the catalog, with Remove All for the last. Follows [summaries] for as long as the process lives.
 */
internal class PendingScansNotifier(
    private val summaries: Flow<PendingScanSummary>,
    private val notifications: PendingScanNotifications,
) {
    @Volatile private var latest: PendingScanSummary? = null

    fun start(scope: CoroutineScope) {
        notifications.createChannel()
        scope.launch {
            summaries.collect { summary ->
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
            notifications.cancel()
            return
        }
        // Without the POST_NOTIFICATIONS grant (Android 13+) there's nothing to post to.
        if (!notifications.areEnabled) return
        notifications.post(notice)
    }
}
