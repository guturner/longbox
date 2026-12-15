package com.guturner.longbox.ui.sorting

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.ui.FillingUpOnDark
import com.guturner.longbox.ui.FillingUpOnLight
import com.guturner.longbox.ui.NearlyFullOnDark
import com.guturner.longbox.ui.NearlyFullOnLight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShelfZoomTest {

    private fun container(
        kind: ContainerKind,
        count: Int,
    ) = Container(ContainerId("c"), "Long Box 1", kind, count, createdAtEpochMillis = 0)

    @Test
    fun testZoomRangesFromTwoToSixAcross() {
        // Then
        assertEquals(listOf(2, 3, 4, 5, 6, 8, 12), ShelfZoom.entries.map { it.slotsAcross })
        assertEquals(3, ShelfZoom.DEFAULT.slotsAcross)
    }

    @Test
    fun testZoomingStepsOneLevelAtATime() {
        // Then
        assertEquals(ShelfZoom.DETAILED, ShelfZoom.STANDARD.zoomedIn)
        assertEquals(ShelfZoom.COMPACT, ShelfZoom.STANDARD.zoomedOut)
    }

    @Test
    fun testZoomingStopsAtEitherEnd() {
        // Then
        assertEquals(ShelfZoom.DETAILED, ShelfZoom.DETAILED.zoomedIn)
        assertEquals(ShelfZoom.WHOLE_SHELF, ShelfZoom.WHOLE_SHELF.zoomedOut)
    }

    @Test
    fun testZoomingInShowsMore() {
        // Then: the fill bar and kind only up close, the menu while there's room to tap it
        assertEquals(listOf(true, true, false, false, false, false, false), ShelfZoom.entries.map { it.detail.showFill })
        assertEquals(listOf(true, true, false, false, false, false, false), ShelfZoom.entries.map { it.detail.showKind })
        assertEquals(listOf(true, true, true, false, false, false, false), ShelfZoom.entries.map { it.detail.showMenu })
        assertEquals(listOf(false, false, true, true, true, true, true), ShelfZoom.entries.map { it.detail.vertical })
    }

    @Test
    fun testFillTextForABox() {
        // Then
        assertEquals("108/150 · 72%", fillText(container(ContainerKind.SHORT_BOX, 108)))
        assertEquals("60/300 · 20%", fillText(container(ContainerKind.LONG_BOX, 60)))
    }

    @Test
    fun testFillTextForAStackIsJustTheCount() {
        // Then
        assertEquals("18 comics", fillText(container(ContainerKind.STACK, 18)))
        assertEquals("1 comic", fillText(container(ContainerKind.STACK, 1)))
    }

    @Test
    fun testCompactCount() {
        // Then
        assertEquals("108/150", compactCount(container(ContainerKind.SHORT_BOX, 108)))
        assertEquals("18", compactCount(container(ContainerKind.STACK, 18)))
    }

    @Test
    fun testDividersTakeRoomInTheCounts() {
        // Given: a short box with 108 comics and two dividers (FEAT-47)
        val dividers = listOf(0, 1).map { ComicBookDivider(ComicBookDividerId("d$it"), "", ComicBookDividerColor.BLACK, it) }
        val box = container(ContainerKind.SHORT_BOX, 108).copy(dividers = dividers)

        // Then
        assertEquals("108/148", compactCount(box))
        assertEquals("108/148 · 72%", fillText(box))
        assertEquals(0.5f, fillFraction(container(ContainerKind.SHORT_BOX, 74).copy(dividers = dividers)))
    }

    @Test
    fun testABoxFullOfDividersIsFull() {
        // Given: no room left for comics
        val dividers = (0 until 150).map { ComicBookDivider(ComicBookDividerId("d$it"), "", ComicBookDividerColor.BLACK, it) }
        val box = container(ContainerKind.SHORT_BOX, 0).copy(dividers = dividers)

        // Then
        assertEquals(1f, fillFraction(box))
        assertEquals("0/0 · 100%", fillText(box))
    }

    @Test
    fun testFillFraction() {
        // Then
        assertEquals(0.5f, fillFraction(container(ContainerKind.SHORT_BOX, 75)))
        assertEquals(1f, fillFraction(container(ContainerKind.SHORT_BOX, 160)))
        assertNull(fillFraction(container(ContainerKind.STACK, 18)))
    }

    @Test
    fun testFillLabelKeepsItsColourWhileThereIsRoom() {
        // Then: 119/150 is 79%
        assertNull(fillLabelColor(container(ContainerKind.SHORT_BOX, 119).fillLevel, onDark = true))
        assertNull(fillLabelColor(container(ContainerKind.STACK, 5_000).fillLevel, onDark = false))
    }

    @Test
    fun testFillLabelTurnsAmberFromEightyPercent() {
        // Then: 120/150 is 80%
        assertEquals(FillingUpOnDark, fillLabelColor(container(ContainerKind.SHORT_BOX, 120).fillLevel, onDark = true))
        assertEquals(FillingUpOnLight, fillLabelColor(container(ContainerKind.LONG_BOX, 284).fillLevel, onDark = false))
    }

    @Test
    fun testFillLabelTurnsRedFromNinetyFivePercent() {
        // Then: 285/300 is 95%
        assertEquals(NearlyFullOnDark, fillLabelColor(container(ContainerKind.LONG_BOX, 285).fillLevel, onDark = true))
        assertEquals(NearlyFullOnLight, fillLabelColor(container(ContainerKind.SHORT_BOX, 150).fillLevel, onDark = false))
    }

    @Test
    fun testLeftAndRightArrowsPanTheShelves() {
        // Then: FIX-73
        assertEquals(PanStep.LEFT, shelfPanFor(Key.DirectionLeft))
        assertEquals(PanStep.RIGHT, shelfPanFor(Key.DirectionRight))
    }

    @Test
    fun testOtherKeysDontPan() {
        // Then: up and down stay with the shelves' own scrolling
        assertNull(shelfPanFor(Key.DirectionUp))
        assertNull(shelfPanFor(Key.DirectionDown))
        assertNull(shelfPanFor(Key.A))
    }

    @Test
    fun testPanRightShowsOneMoreContainer() {
        // Then: 100 px per container, 400 px to scroll
        assertEquals(100, shelfPanTarget(currentPx = 0, maxPx = 400, slotPx = 100, PanStep.RIGHT))
        assertEquals(300, shelfPanTarget(currentPx = 200, maxPx = 400, slotPx = 100, PanStep.RIGHT))
    }

    @Test
    fun testPanLeftShowsOneMoreContainer() {
        // Then
        assertEquals(100, shelfPanTarget(currentPx = 200, maxPx = 400, slotPx = 100, PanStep.LEFT))
    }

    @Test
    fun testPanFromPartWayLinesTheContainersUpAgain() {
        // Given: a swipe left the shelves 40 px into the third container

        // Then: each arrow goes to the nearest container edge that way
        assertEquals(300, shelfPanTarget(currentPx = 240, maxPx = 400, slotPx = 100, PanStep.RIGHT))
        assertEquals(200, shelfPanTarget(currentPx = 240, maxPx = 400, slotPx = 100, PanStep.LEFT))
    }

    @Test
    fun testPanStopsAtEitherEnd() {
        // Then
        assertEquals(0, shelfPanTarget(currentPx = 0, maxPx = 400, slotPx = 100, PanStep.LEFT))
        assertEquals(0, shelfPanTarget(currentPx = 60, maxPx = 400, slotPx = 100, PanStep.LEFT))
        assertEquals(400, shelfPanTarget(currentPx = 400, maxPx = 400, slotPx = 100, PanStep.RIGHT))
        assertEquals(350, shelfPanTarget(currentPx = 300, maxPx = 350, slotPx = 100, PanStep.RIGHT))
    }

    @Test
    fun testNothingToPanWhenEverythingFits() {
        // Then: zoomed out, the shelves don't scroll
        assertEquals(0, shelfPanTarget(currentPx = 0, maxPx = 0, slotPx = 100, PanStep.RIGHT))
    }

    @Test
    fun testPanWithNoWidthStillStaysInRange() {
        // Then: a zero-width container (mid-layout) doesn't divide by zero
        assertEquals(1, shelfPanTarget(currentPx = 0, maxPx = 400, slotPx = 0, PanStep.RIGHT))
    }

    @Test
    fun testZoomedAllTheWayOutAWholeShelfFits() {
        // Then (FEAT-50)
        assertEquals(ShelfLayout.SLOTS_PER_SHELF, ShelfZoom.entries.last().slotsAcross)
        assertEquals(ShelfZoom.WHOLE_SHELF, ShelfZoom.OVERVIEW.zoomedOut.zoomedOut)
    }

    @Test
    fun testPillsGetSmallerAsMoreFitAcross() {
        // Then: further out never makes a container taller
        ShelfZoom.entries.zipWithNext().drop(2).forEach { (closer, further) ->
            assertTrue(further.detail.height <= closer.detail.height, "$further is taller than $closer")
            assertTrue(further.detail.pictureSize <= closer.detail.pictureSize, "$further has a bigger picture than $closer")
        }
    }

    @Test
    fun testShelvesShowAsManySlotsAsFitAcross() {
        // Given
        val shelves = listOf(listOf<Any?>("a", "b", "c") + List(9) { null })

        // Then
        assertEquals(3, slotsShown(shelves, ShelfZoom.STANDARD))
        assertEquals(6, slotsShown(shelves, ShelfZoom.OVERVIEW))
        assertEquals(12, slotsShown(shelves, ShelfZoom.WHOLE_SHELF))
    }

    @Test
    fun testAContainerAtTheEndOfAShelfWidensEveryShelfToTwelve() {
        // Given: one container in the last of 12 slots (FEAT-50)
        val shelves = listOf(List<Any?>(11) { null } + "l", listOf<Any?>("a") + List(11) { null })

        // Then: every shelf scrolls out to it, and never past the end of a shelf
        assertEquals(12, slotsShown(shelves, ShelfZoom.STANDARD))
        assertEquals(12, slotsShown(shelves, ShelfZoom.WIDE))
    }

    @Test
    fun testShelvesWidenToTheFurthestContainer() {
        // Given: a container in slot 5 of the second shelf
        val shelves = listOf(listOf<Any?>("a") + List(11) { null }, listOf<Any?>(null, null, null, null, "e") + List(7) { null })

        // Then: zoomed in, every shelf shows 5 slots and they scroll sideways
        assertEquals(5, slotsShown(shelves, ShelfZoom.DETAILED))
    }

    @Test
    fun testEmptyShelvesShowAsManySlotsAsFitAcross() {
        // Then
        assertEquals(4, slotsShown(emptyList(), ShelfZoom.COMPACT))
    }

    @Test
    fun testPinchingApartZoomsIn() {
        // Given
        val stepper = ShelfZoomStepper()

        // When: fingers spread a little at a time
        val steps = listOf(1.1f, 1.1f, 1.1f).map { stepper.pinch(it) }

        // Then: one step once they've spread far enough, then it starts counting again
        assertEquals(listOf(null, null, ZoomStep.IN), steps)
        assertNull(stepper.pinch(1.1f))
    }

    @Test
    fun testPinchingTogetherZoomsOut() {
        // Given
        val stepper = ShelfZoomStepper()

        // Then
        assertEquals(ZoomStep.OUT, stepper.pinch(0.75f))
    }

    @Test
    fun testANewPinchStartsCountingAgain() {
        // Given
        val stepper = ShelfZoomStepper()
        stepper.pinch(1.2f)

        // When
        stepper.endPinch()

        // Then
        assertNull(stepper.pinch(1.1f))
    }

    @Test
    fun testWheelAwayZoomsInAndTowardsZoomsOut() {
        // Then
        assertEquals(ZoomStep.IN, ShelfZoomStepper().wheel(-1f, atMillis = 0))
        assertEquals(ZoomStep.OUT, ShelfZoomStepper().wheel(1f, atMillis = 0))
        assertNull(ShelfZoomStepper().wheel(0f, atMillis = 0))
    }

    @Test
    fun testOneWheelTurnIsOneStep() {
        // Given: a wheel or trackpad sends a burst of events for one turn
        val stepper = ShelfZoomStepper()

        // When
        val steps = listOf(0L, 16L, 32L, 200L).map { stepper.wheel(-1f, atMillis = it) }

        // Then
        assertEquals(listOf(ZoomStep.IN, null, null, ZoomStep.IN), steps)
    }

    @Test
    fun testDroppingSkipsSlotsScrolledOutOfSight() {
        // Given: slot 3 is scrolled off to the right, so its rectangle is empty at the edge
        val slots = mapOf(0 to Rect(0f, 0f, 100f, 80f), 1 to Rect(110f, 0f, 210f, 80f), 3 to Rect(300f, 0f, 300f, 80f))

        // When: dropped right at the edge
        val nearest = computeNearestSlot(Offset(299f, 40f), slots)

        // Then
        assertEquals(1, nearest)
    }

    @Test
    fun testDroppingWithNoSlotOnScreen() {
        // Then
        assertNull(computeNearestSlot(Offset(10f, 10f), emptyMap()))
    }
}
