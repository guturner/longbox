package com.guturner.longbox.android

import com.guturner.longbox.domain.collecting.entities.PendingScanSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** FEAT-39: what the pending scans status bar notification says. */
class PendingScanNoticeTest {

    @Test
    fun testNoNotificationWhenNothingIsWaiting() {
        assertNull(pendingScanNotice(PendingScanSummary()))
    }

    @Test
    fun testScansInFlightWithFailures() {
        // Given / When
        val notice = pendingScanNotice(PendingScanSummary(savedOffline = 1, processing = 2, lookupFailed = 3))

        // Then: failures aren't "pending", but Remove All is offered for them
        assertEquals(
            PendingScanNotice(
                title = "3 scans pending",
                text = "1 saved offline · 2 still processing · 3 not in catalog",
                showRemoveAll = true,
                ongoing = true,
            ),
            notice,
        )
    }

    @Test
    fun testOneScanProcessing() {
        assertEquals(
            PendingScanNotice(title = "1 scan pending", text = "1 still processing", showRemoveAll = false, ongoing = true),
            pendingScanNotice(PendingScanSummary(processing = 1)),
        )
    }

    @Test
    fun testOnlyFailuresLeftCanBeSwipedAway() {
        assertEquals(
            PendingScanNotice(title = "2 scans not found in the catalog", text = "2 not in catalog", showRemoveAll = true, ongoing = false),
            pendingScanNotice(PendingScanSummary(lookupFailed = 2)),
        )
        assertEquals("1 scan not found in the catalog", pendingScanNotice(PendingScanSummary(lookupFailed = 1))?.title)
    }

    @Test
    fun testOfflineOnly() {
        assertEquals(
            PendingScanNotice(title = "2 scans pending", text = "2 saved offline", showRemoveAll = false, ongoing = true),
            pendingScanNotice(PendingScanSummary(savedOffline = 2)),
        )
    }
}
