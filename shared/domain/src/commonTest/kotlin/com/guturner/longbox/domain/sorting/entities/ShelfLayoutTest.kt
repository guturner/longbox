package com.guturner.longbox.domain.sorting.entities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
}
