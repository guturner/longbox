package com.guturner.longbox.android

import com.guturner.longbox.domain.collecting.entities.PendingScanSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-39: when the pending scans notification shows, changes, and goes away. */
class PendingScansNotifierTest {

    /** Records what would reach the notification system. */
    private class RecordingNotifications : PendingScanNotifications {
        override var areEnabled = true
        var channels = 0
        val shown = mutableListOf<PendingScanNotice?>()

        override fun createChannel() {
            channels++
        }

        override fun post(notice: PendingScanNotice) {
            shown += notice
        }

        override fun cancel() {
            shown += null
        }
    }

    private val summaries = MutableStateFlow(PendingScanSummary())
    private val notifications = RecordingNotifications()
    private val notifier = PendingScansNotifier(summaries, notifications)

    /** Runs each summary straight through as it's emitted, so the test needs no scheduler. */
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun noticeFor(summary: PendingScanSummary) = pendingScanNotice(summary)

    @Test
    fun testStartsWithAChannelAndNothingShown() {
        // When
        notifier.start(scope)

        // Then: nothing waiting, so it's cleared rather than posted
        assertEquals(1, notifications.channels)
        assertEquals(listOf<PendingScanNotice?>(null), notifications.shown)
    }

    @Test
    fun testFollowsTheSummaryUntilNothingIsWaiting() {
        // Given
        notifier.start(scope)
        val processing = PendingScanSummary(processing = 2)
        val failed = PendingScanSummary(lookupFailed = 1)

        // When: scans come in, one fails, then it's removed
        summaries.value = processing
        summaries.value = failed
        summaries.value = PendingScanSummary()

        // Then
        assertEquals(listOf(null, noticeFor(processing), noticeFor(failed), null), notifications.shown)
    }

    @Test
    fun testPostsNothingWhileNotificationsAreNotAllowed() {
        // Given: Android 13+ before the user answers the prompt
        notifications.areEnabled = false
        notifier.start(scope)

        // When
        summaries.value = PendingScanSummary(savedOffline = 1)

        // Then: still cleared when empty, but nothing posted
        assertEquals(listOf<PendingScanNotice?>(null), notifications.shown)
    }

    @Test
    fun testRefreshPostsWhatsWaitingOnceAllowed() {
        // Given: a scan waited while notifications weren't allowed
        notifications.areEnabled = false
        notifier.start(scope)
        val offline = PendingScanSummary(savedOffline = 1)
        summaries.value = offline

        // When: the user allows them, and the app comes back to the front
        notifications.areEnabled = true
        notifier.refresh()

        // Then
        assertEquals(listOf(null, noticeFor(offline)), notifications.shown)
    }

    @Test
    fun testRefreshBeforeAnySummaryDoesNothing() {
        // When: resumed before the collection has emitted anything
        notifier.refresh()

        // Then
        assertEquals(emptyList<PendingScanNotice?>(), notifications.shown)
        assertEquals(0, notifications.channels)
    }
}
