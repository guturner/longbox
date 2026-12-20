package com.guturner.longbox.android

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComicBarcodeConfirmerTest {

    private val confirmer = ComicBarcodeConfirmer()
    private var now = 0L

    @Test
    fun testCompletesOnceBothHalvesAreConfirmed() {
        // Given / When: seven good frames aren't enough…
        val early = frames(7, MAIN, ADD_ON)

        // …the eighth confirms the main code, and the add-on (confirmed since its fourth read) with it
        val last = frame(MAIN, ADD_ON)

        // Then
        assertNull(early.completed)
        assertFalse(early.mainFound)
        assertEquals(AddOnStatus.FOUND, early.addOn, "The add-on turns green on its own once it has read 4 times")
        assertEquals(ScanProgress(mainFound = true, addOn = AddOnStatus.FOUND, completed = ComicBarcodeRead(MAIN, ADD_ON)), last)
    }

    @Test
    fun testMainCodeAloneIsNotAScanWhileTheAddOnIsMissing() {
        // Given / When: the main code reads steadily, the add-on never does
        val progress = frames(8, MAIN, null)

        // Then: the main hint is green, the add-on hint still red, nothing sent yet
        assertEquals(ScanProgress(mainFound = true, addOn = AddOnStatus.SEEKING), progress)
    }

    @Test
    fun testMisreadAddOnIsOutvoted() {
        // Given: the first add-on read is wrong
        frame(MAIN, MISREAD_ADD_ON)

        // When: the real one reads from then on
        val progress = frames(7, MAIN, ADD_ON)

        // Then: the misread was not locked in by being seen first
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), progress.completed)
    }

    @Test
    fun testAddOnSeenInFewerThanFourFramesIsNotEnough() {
        // Given / When: the add-on reads only three times among the main code's reads
        frames(3, MAIN, ADD_ON)
        val progress = frames(5, MAIN, null)

        // Then
        assertEquals(AddOnStatus.SEEKING, progress.addOn)
        assertNull(progress.completed)
    }

    @Test
    fun testAddOnArrivingAfterTheMainCodeCompletesTheScan() {
        // Given: main code confirmed, add-on still missing
        frames(8, MAIN, null)

        // When: the user tilts the book and the add-on reads
        frames(3, MAIN, ADD_ON)
        val progress = frame(MAIN, ADD_ON)

        // Then
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), progress.completed)
    }

    @Test
    fun testBookWithoutAnAddOnCompletesAfterTheGracePeriod() {
        // Given: main code confirmed at t=230 ms, no add-on ever read
        frames(8, MAIN, null)
        val confirmedAt = now

        // When / Then: still waiting at exactly 2.5 s after the main code was confirmed…
        now = confirmedAt + ComicBarcodeConfirmer.MAIN_ONLY_GRACE_MS
        assertNull(confirmer.onFrame(ComicBarcodeRead(MAIN, null), now).completed)

        // …and done just after, with the add-on hint put away
        now++
        val progress = confirmer.onFrame(ComicBarcodeRead(MAIN, null), now)
        assertEquals(ScanProgress(mainFound = true, addOn = AddOnStatus.ABSENT, completed = ComicBarcodeRead(MAIN, null)), progress)
    }

    @Test
    fun testGracePeriodCountsFromTheMainCodeNotTheFirstSighting() {
        // Given: the barcode is seen, then reads only now and then for a while
        frame(MAIN, null)
        repeat(6) { frame(MAIN, null, afterMs = 400) }

        // When: the main code is confirmed at ~2.8 s
        val confirmed = frame(MAIN, null, afterMs = 400)

        // Then: the add-on still gets its own full grace period
        assertTrue(confirmed.mainFound)
        assertNull(frame(MAIN, null, afterMs = 2_000).completed)
    }

    @Test
    fun testAnyAddOnSightingKeepsTheScanWaitingForIt() {
        // Given: the add-on read once, not enough to confirm it
        frames(7, MAIN, null)
        frame(MAIN, ADD_ON)

        // When: long past the grace period
        val progress = frame(MAIN, null, afterMs = 10_000)

        // Then: the book has an add-on, so a 12-digit scan that won't resolve isn't sent
        assertEquals(ScanProgress(mainFound = true, addOn = AddOnStatus.SEEKING), progress)
    }

    @Test
    fun testTwoDigitAddOnIsTreatedAsMissing() {
        // Given: a newsstand periodical code, not a comic's issue supplement
        frames(8, MAIN, "12")

        // When
        val progress = frame(MAIN, "12", afterMs = ComicBarcodeConfirmer.MAIN_ONLY_GRACE_MS + 1)

        // Then: completes as a book with no add-on
        assertEquals(ComicBarcodeRead(MAIN, null), progress.completed)
        assertEquals(AddOnStatus.ABSENT, progress.addOn)
    }

    @Test
    fun testTwelvePlusTwoFormatCompletesWithTheTwoDigitAddOn() {
        // Given: the scanner set to 12 + 2, for Conan the Barbarian #131 (FIX-101)
        val newsstand = ComicBarcodeConfirmer(addOnLength = 2)

        // When
        var progress = ScanProgress()
        repeat(ComicBarcodeConfirmer.CONFIRM_FRAMES) { progress = newsstand.onFrame(ComicBarcodeRead(CONAN, "02"), now.also { now += FRAME_MS }) }

        // Then: sent with its month, without waiting out the grace period
        assertEquals(ScanProgress(mainFound = true, addOn = AddOnStatus.FOUND, completed = ComicBarcodeRead(CONAN, "02")), progress)
    }

    @Test
    fun testTwelvePlusTwoFormatIgnoresFiveDigitAddOns() {
        // Given
        val newsstand = ComicBarcodeConfirmer(addOnLength = 2)

        // When: a direct-market book's 5-digit add-on reads steadily
        repeat(ComicBarcodeConfirmer.CONFIRM_FRAMES) { newsstand.onFrame(ComicBarcodeRead(MAIN, ADD_ON), now.also { now += FRAME_MS }) }
        now += ComicBarcodeConfirmer.MAIN_ONLY_GRACE_MS + 1
        val progress = newsstand.onFrame(ComicBarcodeRead(MAIN, ADD_ON), now)

        // Then: treated as no add-on, as 12 + 5 treats a 2-digit one
        assertEquals(ComicBarcodeRead(MAIN, null), progress.completed)
    }

    @Test
    fun testDefaultFormatIsTwelvePlusFive() {
        assertEquals(5, ComicBarcodeConfirmer().addOnLength)
    }

    @Test
    fun testDifferentCodeStartsOver() {
        // Given: seven good frames
        frames(7, MAIN, ADD_ON)

        // When: a neighbouring comic, or a misread, comes through
        val interrupted = frame(OTHER, null)

        // Then: back to red, and the real code needs eight fresh frames
        assertEquals(ScanProgress(), interrupted)
        assertNull(frames(7, MAIN, ADD_ON).completed)
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), frame(MAIN, ADD_ON).completed)
    }

    @Test
    fun testFramesWithNoBarcodeDoNotBreakTheCount() {
        // Given / When: every other frame fails to decode, as happens with a steady barcode
        repeat(7) {
            frame(MAIN, ADD_ON)
            frame(null)
        }
        val progress = frame(MAIN, ADD_ON)

        // Then
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), progress.completed)
    }

    @Test
    fun testLosingTheBarcodeStartsOver() {
        // Given: part-way through
        frames(7, MAIN, ADD_ON)

        // When: nothing reads for over a second
        frame(null, afterMs = 500)
        val lost = frame(null, afterMs = ComicBarcodeConfirmer.LOST_AFTER_MS)

        // Then
        assertEquals(ScanProgress(), lost)
        assertNull(frame(MAIN, ADD_ON).completed)
    }

    @Test
    fun testCompletedScanIsReportedOnceWhileHeldInView() {
        // Given: completed
        frames(8, MAIN, ADD_ON)

        // When: the comic stays in view
        val held = frames(30, MAIN, ADD_ON)

        // Then: both hints stay green, and it isn't sent again
        assertEquals(ScanProgress(mainFound = true, addOn = AddOnStatus.FOUND), held)
    }

    @Test
    fun testSameComicCanBeScannedAgainAfterLeavingView() {
        // Given: completed, then taken away
        frames(8, MAIN, ADD_ON)
        frame(null, afterMs = ComicBarcodeConfirmer.LOST_AFTER_MS + 1)

        // When: brought back
        val progress = frames(8, MAIN, ADD_ON)

        // Then: a second copy is the scan screen's call, so it's reported again
        assertEquals(ComicBarcodeRead(MAIN, ADD_ON), progress.completed)
    }

    @Test
    fun testNextComicIsScannedRightAway() {
        // Given: one comic completed
        frames(8, MAIN, ADD_ON)

        // When: the next one is slid into view
        val progress = frames(8, OTHER, OTHER_ADD_ON)

        // Then
        assertEquals(ComicBarcodeRead(OTHER, OTHER_ADD_ON), progress.completed)
    }

    @Test
    fun testChangedSinceBuzzesOnceForEachHint() {
        val idle = ScanProgress()
        val mainFound = ScanProgress(mainFound = true)
        val bothFound = ScanProgress(mainFound = true, addOn = AddOnStatus.FOUND)
        val noAddOn = ScanProgress(mainFound = true, addOn = AddOnStatus.ABSENT)

        assertTrue(mainFound.changedSince(idle), "Main code turned green")
        assertTrue(bothFound.changedSince(mainFound), "Add-on turned green")
        assertTrue(ScanProgress(addOn = AddOnStatus.FOUND).changedSince(idle), "Add-on turned green first")
        assertTrue(noAddOn.changedSince(mainFound), "Add-on hint put away")
        assertFalse(mainFound.changedSince(mainFound), "Nothing changed")
        assertFalse(bothFound.copy(completed = ComicBarcodeRead(MAIN, ADD_ON)).changedSince(bothFound), "Completing alone isn't a change")
        assertFalse(idle.changedSince(bothFound), "Turning red again is silent")
    }

    /** Feeds [count] frames 33 ms apart; returns the last progress. */
    private fun frames(
        count: Int,
        main: String,
        addOn: String?,
    ): ScanProgress {
        var progress = ScanProgress()
        repeat(count) { progress = frame(main, addOn) }
        return progress
    }

    private fun frame(
        main: String?,
        addOn: String? = null,
        afterMs: Long = FRAME_MS,
    ): ScanProgress {
        now += afterMs
        return confirmer.onFrame(main?.let { ComicBarcodeRead(it, addOn) }, now)
    }

    private companion object {
        const val FRAME_MS = 33L
        const val MAIN = "759606095582"
        const val CONAN = "071486024989"
        const val ADD_ON = "00111"
        const val MISREAD_ADD_ON = "00911"
        const val OTHER = "761941200019"
        const val OTHER_ADD_ON = "00211"
    }
}
