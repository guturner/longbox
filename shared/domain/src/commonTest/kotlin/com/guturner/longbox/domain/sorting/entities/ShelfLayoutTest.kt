package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.sorting.constants.ContainerKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShelfLayoutTest {

    @Test
    fun testAssignUsesTheRequestedSlots() {
        // Given
        val current = listOf("a" to 1, "b" to 2, "c" to 3)

        // When — c moves to the second row, leaving a gap where it was
        val slots = ShelfLayout.assign(current, listOf("b", "a", null, null, null, null, "c"))

        // Then
        assertEquals(mapOf("b" to 1, "a" to 2, "c" to 7), slots)
    }

    @Test
    fun testAssignTreatsUnknownIdsAsEmptySlots() {
        // Given — "gone" was deleted on another device
        val current = listOf("a" to 1)

        // When
        val slots = ShelfLayout.assign(current, listOf("gone", "a"))

        // Then
        assertEquals(mapOf("a" to 2), slots)
    }

    @Test
    fun testAssignOnlyCountsTheFirstSlotAnIdAppearsIn() {
        // When
        val slots = ShelfLayout.assign(listOf("a" to 1), listOf(null, "a", "a"))

        // Then
        assertEquals(mapOf("a" to 2), slots)
    }

    @Test
    fun testAssignKeepsAnUnmentionedContainerInItsFreeSlot() {
        // Given — "new" was created on another device, after this layout was read
        val current = listOf("a" to 1, "new" to 4)

        // When
        val slots = ShelfLayout.assign(current, listOf(null, "a"))

        // Then
        assertEquals(mapOf("a" to 2, "new" to 4), slots)
    }

    @Test
    fun testAssignMovesAnUnmentionedContainerToTheFirstFreeSlotWhenItsSlotIsTaken() {
        // Given
        val current = listOf("a" to 1, "b" to 2, "new" to 3)

        // When — b is dropped where "new" sits
        val slots = ShelfLayout.assign(current, listOf("a", null, "b"))

        // Then
        assertEquals(mapOf("a" to 1, "b" to 3, "new" to 2), slots)
    }

    @Test
    fun testAssignPlacesUnplacedContainersInTheFirstFreeSlots() {
        // When
        val slots = ShelfLayout.assign(listOf("a" to 0, "b" to 0), listOf(null, "x"))

        // Then
        assertEquals(mapOf("a" to 1, "b" to 2), slots)
    }

    @Test
    fun testGridExpandsSlotsWithGaps() {
        // When
        val grid = ShelfLayout.grid(listOf("a" to 3, "b" to 1))

        // Then
        assertEquals(listOf("b", null, "a"), grid)
    }

    @Test
    fun testGridLeavesOutUnplacedAndCollidingContainers() {
        // When
        val grid = ShelfLayout.grid(listOf("a" to 1, "b" to 1, "c" to 0))

        // Then
        assertEquals(listOf<String?>("a"), grid)
    }

    @Test
    fun testGridOfNothingIsEmpty() {
        assertEquals(emptyList<String?>(), ShelfLayout.grid(emptyList<Pair<String, Int>>()))
    }

    @Test
    fun testIsInCreationOrderIgnoresGapsFromDeletes() {
        assertTrue(ShelfLayout.isInCreationOrder(listOf("a" to 1, "b" to 3, "c" to 4)))
        assertFalse(ShelfLayout.isInCreationOrder(listOf("a" to 2, "b" to 1)))
    }

    @Test
    fun testWidenedSlotKeepsEachContainerOnItsShelfInItsPlace() {
        // Given: shelves held 3, so slots 1-3 were shelf 1, 4-6 shelf 2 and 7-9 shelf 3
        val legacy = (1..9).toList()

        // When: widened to 6 (FEAT-34)
        val widened = legacy.map { ShelfLayout.widenedSlot(it, from = 3, to = 6) }

        // Then: shelf 1 is still slots 1-3, shelf 2 now starts at slot 7 and shelf 3 at slot 13
        assertEquals(listOf(1, 2, 3, 7, 8, 9, 13, 14, 15), widened)
    }

    @Test
    fun testSixSlotShelvesWidenToTwelve() {
        // Given: shelves held 6 (FEAT-34), so slots 1-6 were shelf 1 and 7-12 shelf 2; one more at the start of shelf 3
        val sixWide = (1..13).toList()

        // When (FEAT-50)
        val widened = sixWide.map { ShelfLayout.widenedSlot(it, from = ShelfLayout.SIX_SLOTS_PER_SHELF) }

        // Then: shelf 2 now starts at slot 13 and shelf 3 at slot 25
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 13, 14, 15, 16, 17, 18, 25), widened)
    }

    @Test
    fun testWideningInStepsMatchesWideningStraightThrough() {
        // Given: a layout saved before FEAT-34, on a device that missed FEAT-34's update
        val legacy = (1..30).toList()

        // When
        val inSteps = legacy.map { ShelfLayout.widenedSlot(ShelfLayout.widenedSlot(it, from = 3, to = 6), from = 6) }
        val straight = legacy.map { ShelfLayout.widenedSlot(it, from = ShelfLayout.LEGACY_SLOTS_PER_SHELF) }

        // Then
        assertEquals(straight, inSteps)
    }

    @Test
    fun testWidenedSlotLeavesUnplacedContainersUnplaced() {
        // Then
        assertEquals(0, ShelfLayout.widenedSlot(0, from = 6))
        assertEquals(-1, ShelfLayout.widenedSlot(-1, from = 6))
    }

    @Test
    fun testWidenedSlotToTheSameWidthChangesNothing() {
        // Then
        assertEquals((1..25).toList(), (1..25).map { ShelfLayout.widenedSlot(it, from = ShelfLayout.SLOTS_PER_SHELF) })
    }

    @Test
    fun testShelvesNeverNarrow() {
        // Then
        assertFailsWith<IllegalArgumentException> { ShelfLayout.widenedSlot(1, from = 12, to = 6) }
        assertFailsWith<IllegalArgumentException> { ShelfLayout.widenedSlot(1, from = 0) }
    }

    @Test
    fun testWidenedLayoutKeepsShelvesAndGaps() {
        // Given: a, b on shelf 1; c in the middle of shelf 2
        val sixWide = listOf("a", "b", null, null, null, null, null, null, "c")

        // When
        val widened = ShelfLayout.widened(sixWide, from = ShelfLayout.SIX_SLOTS_PER_SHELF)

        // Then: shelf 2 starts at index 12, so c is at 14
        assertEquals(listOf("a", "b") + List<String?>(12) { null } + "c", widened)
    }

    @Test
    fun testWidenedLayoutFromThreeSlotShelves() {
        // Given: a, b on shelf 1; c in the middle of shelf 2
        val legacy = listOf("a", "b", null, null, "c")

        // When
        val widened = ShelfLayout.widened(legacy, from = ShelfLayout.LEGACY_SLOTS_PER_SHELF)

        // Then
        assertEquals(listOf("a", "b") + List<String?>(11) { null } + "c", widened)
    }

    @Test
    fun testWidenedLayoutOfNothingIsEmpty() {
        // Then
        assertEquals(emptyList<String?>(), ShelfLayout.widened(emptyList<String?>(), from = 6))
    }

    @Test
    fun testShelvesHoldTwelveSlotsEach() {
        // Given
        val layout = listOf("a", null, "b") + List<String?>(9) { null } + "c"

        // When
        val shelves = ShelfLayout.shelves(layout)

        // Then: the last shelf is padded with empty slots
        assertEquals(
            listOf(listOf("a", null, "b") + List<String?>(9) { null }, listOf<String?>("c") + List<String?>(11) { null }),
            shelves,
        )
    }

    @Test
    fun testCapacityOfEachKind() {
        // Then
        assertNull(ContainerKind.STACK.capacity)
        assertEquals(150, ContainerKind.SHORT_BOX.capacity)
        assertEquals(300, ContainerKind.LONG_BOX.capacity)
    }
}
