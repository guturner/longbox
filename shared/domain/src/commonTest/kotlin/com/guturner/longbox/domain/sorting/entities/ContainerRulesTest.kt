package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The rules for a box's room, its name and the Overflow box: one copy, used by the apps and the server alike. */
class ContainerRulesTest {

    private fun box(
        entryCount: Int,
        dividers: Int = 0,
        kind: ContainerKind = ContainerKind.SHORT_BOX,
    ) = Container(
        id = ContainerId("box"),
        name = "Box",
        kind = kind,
        entryCount = entryCount,
        createdAtEpochMillis = 0,
        dividers = List(dividers) { ComicBookDivider(ComicBookDividerId("d$it"), "", ComicBookDividerColor.BLACK, it) },
    )

    @Test
    fun testEachDividerTakesTheRoomOfOneComic() {
        // Then
        assertEquals(150, ContainerKind.SHORT_BOX.capacityWith(0))
        assertEquals(148, ContainerKind.SHORT_BOX.capacityWith(2))
        assertEquals(0, ContainerKind.SHORT_BOX.capacityWith(200))
        assertNull(ContainerKind.STACK.capacityWith(5))
        assertEquals(148, box(entryCount = 0, dividers = 2).capacity)
    }

    @Test
    fun testABoxHasRoomUntilComicsAndDividersFillIt() {
        // Then
        assertTrue(ContainerKind.SHORT_BOX.hasRoomFor(1, occupied = 147, dividers = 2))
        assertFalse(ContainerKind.SHORT_BOX.hasRoomFor(1, occupied = 148, dividers = 2))
        assertTrue(ContainerKind.SHORT_BOX.hasRoomFor(3, occupied = 145, dividers = 2))
        assertFalse(ContainerKind.SHORT_BOX.hasRoomFor(4, occupied = 145, dividers = 2))
        assertTrue(box(entryCount = 149).hasRoomFor(1))
        assertFalse(box(entryCount = 149, dividers = 1).hasRoomFor(1))
        assertTrue(box(entryCount = 0).hasRoomFor(10, occupied = 140))
    }

    @Test
    fun testAStackNeverFills() {
        // Then
        assertTrue(ContainerKind.STACK.hasRoomFor(10_000, occupied = 10_000, dividers = 0))
        assertTrue(box(entryCount = 5_000, kind = ContainerKind.STACK).hasRoomFor(1))
    }

    @Test
    fun testANameIsUpToAHundredCharactersOnceTrimmed() {
        // Then
        assertNull(Container.nameProblem("a".repeat(100)))
        assertNull(Container.nameProblem("  " + "a".repeat(100) + "  "))
        assertNull(Container.nameProblem(""))
        assertEquals("Names can be up to 100 characters.", Container.nameProblem("a".repeat(101)))
    }

    @Test
    fun testOverflowBoxesAreNumberedFromTheSecond() {
        // Then
        assertEquals("Overflow", OverflowBox.nextName(emptySet()))
        assertEquals("Overflow 2", OverflowBox.nextName(setOf("Overflow")))
        assertEquals("Overflow 3", OverflowBox.nextName(setOf("Overflow", "Overflow 2", "Overflow 4")))
        assertEquals(ContainerKind.LONG_BOX, OverflowBox.KIND)
    }

    @Test
    fun testOnlyOverflowNamesAreOverflowBoxes() {
        // Then
        listOf("Overflow", "Overflow 2", "Overflow 12").forEach { assertTrue(OverflowBox.isOverflowName(it), it) }
        listOf("Overflow ", "Overflow two", "Overflowing", "My Overflow", "overflow").forEach { assertFalse(OverflowBox.isOverflowName(it), it) }
    }

    @Test
    fun testAContainerCountedAfterTheLibrarySyncedIsAheadOfIt() {
        // Given
        val counted = box(entryCount = 40).copy(countedAtEpochMillis = 1_000)

        // Then: until the library syncs again, or if it never has
        assertTrue(counted.isAheadOfLibrary(syncedComics = 0, librarySyncedAtEpochMillis = 999))
        assertTrue(counted.isAheadOfLibrary(syncedComics = 0, librarySyncedAtEpochMillis = null))
        assertFalse(counted.isAheadOfLibrary(syncedComics = 0, librarySyncedAtEpochMillis = 1_000))
    }

    @Test
    fun testAContainerIsNotAheadWhenTheComicsMatchOrItsCountHasNoTime() {
        // Then
        assertFalse(box(entryCount = 40).copy(countedAtEpochMillis = 1_000).isAheadOfLibrary(syncedComics = 40, librarySyncedAtEpochMillis = null))
        assertFalse(box(entryCount = 40).isAheadOfLibrary(syncedComics = 0, librarySyncedAtEpochMillis = null))
    }
}
