package com.guturner.longbox.android

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ComicBarcodeConfirmerTest {

    private val confirmer = ComicBarcodeConfirmer()

    @Test
    fun testEmitsAfterThreeMatchingFramesWithAddOn() {
        // Given / When
        assertNull(confirmer.onFrame(MAIN, ADD_ON, nowMillis = 0))
        assertNull(confirmer.onFrame(MAIN, ADD_ON, nowMillis = 33))
        val read = confirmer.onFrame(MAIN, ADD_ON, nowMillis = 66)

        // Then
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), read)
    }

    @Test
    fun testMisreadInTheMiddleRestartsConfirmation() {
        // Given: two good frames, then a blurred frame reads as a different code
        confirmer.onFrame(MAIN, ADD_ON, nowMillis = 0)
        confirmer.onFrame(MAIN, ADD_ON, nowMillis = 33)
        assertNull(confirmer.onFrame(MISREAD, null, nowMillis = 66))

        // When / Then: the real code needs three fresh frames, not one
        assertNull(confirmer.onFrame(MAIN, ADD_ON, nowMillis = 99))
        assertNull(confirmer.onFrame(MAIN, ADD_ON, nowMillis = 132))
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), confirmer.onFrame(MAIN, ADD_ON, nowMillis = 165))
    }

    @Test
    fun testAddOnSeenOnlyInALaterFrameIsKept() {
        // Given: the small add-on clips at the frame edge at first
        confirmer.onFrame(MAIN, null, nowMillis = 0)
        confirmer.onFrame(MAIN, null, nowMillis = 33)

        // When: it comes into view on the third frame
        val read = confirmer.onFrame(MAIN, ADD_ON, nowMillis = 66)

        // Then
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), read)
    }

    @Test
    fun testAddOnSeenOnlyInTheFirstFrameIsKept() {
        // Given / When: the add-on drops out of view after the first frame
        confirmer.onFrame(MAIN, ADD_ON, nowMillis = 0)
        confirmer.onFrame(MAIN, null, nowMillis = 33)
        val read = confirmer.onFrame(MAIN, null, nowMillis = 66)

        // Then
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), read)
    }

    @Test
    fun testFirstAddOnInTheWindowWins() {
        // Given / When: a later frame misreads the add-on
        confirmer.onFrame(MAIN, ADD_ON, nowMillis = 0)
        confirmer.onFrame(MAIN, "00911", nowMillis = 33)
        val read = confirmer.onFrame(MAIN, "00911", nowMillis = 66)

        // Then
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), read)
    }

    @Test
    fun testWaitsForAddOnUntilGracePeriodEnds() {
        // Given: three confirmed frames, but no add-on yet
        assertNull(confirmer.onFrame(MAIN, null, nowMillis = 0))
        assertNull(confirmer.onFrame(MAIN, null, nowMillis = 33))
        assertNull(confirmer.onFrame(MAIN, null, nowMillis = 66), "Must keep waiting for the add-on, which identifies the issue")

        // When / Then: still waiting at exactly 2.5 s…
        assertNull(confirmer.onFrame(MAIN, null, nowMillis = 2_500))

        // …and accepts the main code alone just after, so pre-1990s books still scan
        assertEquals(ComicBarcodeRead(MAIN, null), confirmer.onFrame(MAIN, null, nowMillis = 2_501))
    }

    @Test
    fun testAddOnArrivingDuringGracePeriodIsUsed() {
        // Given: confirmed, still waiting on the add-on
        confirmer.onFrame(MAIN, null, nowMillis = 0)
        confirmer.onFrame(MAIN, null, nowMillis = 33)
        confirmer.onFrame(MAIN, null, nowMillis = 66)

        // When: the user tilts the book and the add-on reads
        val read = confirmer.onFrame(MAIN, ADD_ON, nowMillis = 1_200)

        // Then: emitted straight away, with the add-on
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), read)
    }

    @Test
    fun testGracePeriodRestartsWhenTheCodeChanges() {
        // Given: one comic in view for two seconds, then the user moves to the next one
        confirmer.onFrame(MISREAD, null, nowMillis = 0)
        confirmer.onFrame(MISREAD, null, nowMillis = 2_000)
        confirmer.onFrame(MAIN, null, nowMillis = 2_100)
        confirmer.onFrame(MAIN, null, nowMillis = 2_133)

        // When / Then: the new comic gets its own 2.5 s to show its add-on
        assertNull(confirmer.onFrame(MAIN, null, nowMillis = 4_600))
        assertEquals(ComicBarcodeRead(MAIN, null), confirmer.onFrame(MAIN, null, nowMillis = 4_601))
    }

    @Test
    fun testTwoDigitAddOnIsTreatedAsMissing() {
        // Given: a newsstand periodical code, not a comic's issue supplement
        confirmer.onFrame(MAIN, "12", nowMillis = 0)
        confirmer.onFrame(MAIN, "12", nowMillis = 33)

        // When
        val beforeGrace = confirmer.onFrame(MAIN, "12", nowMillis = 66)
        val afterGrace = confirmer.onFrame(MAIN, "12", nowMillis = 2_501)

        // Then: waits as if there were no add-on, then reports none
        assertNull(beforeGrace)
        assertEquals(ComicBarcodeRead(MAIN, null), afterGrace)
    }

    @Test
    fun testKeepsReportingWhileBarcodeStaysInView() {
        // Given: the first read was accepted
        confirmer.onFrame(MAIN, ADD_ON, nowMillis = 0)
        confirmer.onFrame(MAIN, ADD_ON, nowMillis = 33)
        confirmer.onFrame(MAIN, ADD_ON, nowMillis = 66)

        // When / Then: it starts over, and reports again after three more frames —
        // the scan screen's repeat window is what stops a duplicate add
        assertNull(confirmer.onFrame(MAIN, ADD_ON, nowMillis = 99))
        assertNull(confirmer.onFrame(MAIN, ADD_ON, nowMillis = 132))
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), confirmer.onFrame(MAIN, ADD_ON, nowMillis = 165))
    }

    private companion object {
        const val MAIN = "759606095582"
        const val ADD_ON = "00111"
        const val MISREAD = "759606095599"
    }
}
