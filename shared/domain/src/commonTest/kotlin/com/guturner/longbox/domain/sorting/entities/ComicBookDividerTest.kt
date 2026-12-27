package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerFillLevel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** FEAT-47: what a divider can say, and the room dividers take in a box. */
class ComicBookDividerTest {

    private fun dividers(count: Int) = (0 until count).map { ComicBookDivider(ComicBookDividerId("d$it"), "", ComicBookDividerColor.BLACK, it) }

    private fun box(
        kind: ContainerKind,
        entryCount: Int,
        dividerCount: Int,
    ) = Container(ContainerId("box"), "Event Box", kind, entryCount, createdAtEpochMillis = 0, dividers = dividers(dividerCount))

    @Test
    fun testATitleIsOptionalAndUpToTwelveLetters() {
        // Then
        assertNull(ComicBookDividerDraft().problem)
        assertNull(ComicBookDividerDraft("1.1 - Court ").problem)
        assertNull(ComicBookDividerDraft("  DC COMICS   ").problem)
        assertEquals("Divider titles are up to 12 characters.", ComicBookDividerDraft("1.1 - Court o").problem)
    }

    @Test
    fun testTrimmedDropsSurroundingSpaces() {
        // Then
        val padded = ComicBookDividerDraft("  DC COMICS ", ComicBookDividerColor.BLUE)
        assertEquals(ComicBookDividerDraft("DC COMICS", ComicBookDividerColor.BLUE), padded.trimmed())
        assertEquals("", ComicBookDividerDraft("   ").trimmed().title)
    }

    @Test
    fun testDividersCountTowardHowFullABoxIs() {
        // Then: 115 comics is 76% of 150, but 81% of the 141 left by nine dividers
        assertEquals(ContainerFillLevel.ROOMY, box(ContainerKind.SHORT_BOX, 115, 0).fillLevel)
        assertEquals(ContainerFillLevel.FILLING_UP, box(ContainerKind.SHORT_BOX, 115, 9).fillLevel)
        assertEquals(ContainerFillLevel.NEARLY_FULL, box(ContainerKind.SHORT_BOX, 140, 9).fillLevel)
        assertEquals(ContainerFillLevel.NEARLY_FULL, box(ContainerKind.SHORT_BOX, 0, 150).fillLevel)
    }
}
