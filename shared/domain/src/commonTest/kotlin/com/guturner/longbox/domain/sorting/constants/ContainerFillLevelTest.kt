package com.guturner.longbox.domain.sorting.constants

import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.entities.Container
import kotlin.test.Test
import kotlin.test.assertEquals

/** FIX-72: a box's fill label turns amber at 80% and red at 95%. */
class ContainerFillLevelTest {

    private fun box(
        kind: ContainerKind,
        entryCount: Int,
    ) = Container(ContainerId("box"), "Box", kind, entryCount, createdAtEpochMillis = 0)

    @Test
    fun testBelowEightyPercentIsRoomy() {
        // Then
        assertEquals(ContainerFillLevel.ROOMY, ContainerFillLevel.of(0, 150))
        assertEquals(ContainerFillLevel.ROOMY, ContainerFillLevel.of(119, 150))
        assertEquals(ContainerFillLevel.ROOMY, ContainerFillLevel.of(239, 300))
    }

    @Test
    fun testFromEightyPercentIsFillingUp() {
        // Then: 120/150 and 240/300 are exactly 80%
        assertEquals(ContainerFillLevel.FILLING_UP, ContainerFillLevel.of(120, 150))
        assertEquals(ContainerFillLevel.FILLING_UP, ContainerFillLevel.of(240, 300))
        assertEquals(ContainerFillLevel.FILLING_UP, ContainerFillLevel.of(284, 300))
    }

    @Test
    fun testFromNinetyFivePercentIsNearlyFull() {
        // Then: 143/150 shows as 95%, and full or overfilled boxes stay red
        assertEquals(ContainerFillLevel.FILLING_UP, ContainerFillLevel.of(142, 150))
        assertEquals(ContainerFillLevel.NEARLY_FULL, ContainerFillLevel.of(143, 150))
        assertEquals(ContainerFillLevel.NEARLY_FULL, ContainerFillLevel.of(285, 300))
        assertEquals(ContainerFillLevel.NEARLY_FULL, ContainerFillLevel.of(300, 300))
        assertEquals(ContainerFillLevel.NEARLY_FULL, ContainerFillLevel.of(412, 300))
    }

    @Test
    fun testNoLimitIsAlwaysRoomy() {
        // Then
        assertEquals(ContainerFillLevel.ROOMY, ContainerFillLevel.of(5_000, null))
        assertEquals(ContainerFillLevel.ROOMY, ContainerFillLevel.of(1, 0))
    }

    @Test
    fun testContainerFillLevelUsesItsKindsCapacity() {
        // Then
        assertEquals(ContainerFillLevel.ROOMY, box(ContainerKind.STACK, 900).fillLevel)
        assertEquals(ContainerFillLevel.FILLING_UP, box(ContainerKind.SHORT_BOX, 130).fillLevel)
        assertEquals(ContainerFillLevel.ROOMY, box(ContainerKind.LONG_BOX, 130).fillLevel)
        assertEquals(ContainerFillLevel.NEARLY_FULL, box(ContainerKind.LONG_BOX, 290).fillLevel)
    }
}
