package com.guturner.longbox.ui.sorting

import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.Container
import kotlinx.coroutines.runBlocking
import longbox.shared.ui.generated.resources.Res
import longbox.shared.ui.generated.resources.container_longbox_000
import longbox.shared.ui.generated.resources.container_longbox_005
import longbox.shared.ui.generated.resources.container_longbox_050
import longbox.shared.ui.generated.resources.container_longbox_100
import longbox.shared.ui.generated.resources.container_shortbox_000
import longbox.shared.ui.generated.resources.container_shortbox_005
import longbox.shared.ui.generated.resources.container_shortbox_070
import longbox.shared.ui.generated.resources.container_shortbox_075
import longbox.shared.ui.generated.resources.container_shortbox_095
import longbox.shared.ui.generated.resources.container_shortbox_100
import longbox.shared.ui.generated.resources.container_stack_medium
import longbox.shared.ui.generated.resources.container_stack_short
import longbox.shared.ui.generated.resources.container_stack_tall
import org.jetbrains.compose.resources.getDrawableResourceBytes
import org.jetbrains.compose.resources.getSystemResourceEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #220: a box's picture fills up in steps of 5%. */
class ContainerImagesTest {

    private fun imageOf(
        kind: ContainerKind,
        count: Int,
        dividers: Int = 0,
    ) = containerImageRes(
        Container(
            ContainerId("c"),
            "Box",
            kind,
            count,
            createdAtEpochMillis = 0,
            dividers = List(dividers) { ComicBookDivider(ComicBookDividerId("d$it"), "", ComicBookDividerColor.BLACK, it) },
        ),
    )

    @Test
    fun testEveryStepHasItsOwnPicture() {
        // Then: 0% to 100% by 5
        val stepCount = 100 / BOX_IMAGE_STEP_PERCENT + 1
        assertEquals(stepCount, shortBoxImages.distinct().size)
        assertEquals(stepCount, longBoxImages.distinct().size)
    }

    @Test
    fun testEveryPictureIsBundled() = runBlocking {
        // Then
        (shortBoxImages + longBoxImages).forEach {
            assertTrue(getDrawableResourceBytes(getSystemResourceEnvironment(), it).isNotEmpty())
        }
    }

    @Test
    fun testShortBoxRoundsDownToItsStep() {
        // Then: 108/150 is 72%, 112/150 is 74%, 113/150 is 75%
        assertEquals(Res.drawable.container_shortbox_070, imageOf(ContainerKind.SHORT_BOX, 108))
        assertEquals(Res.drawable.container_shortbox_070, imageOf(ContainerKind.SHORT_BOX, 112))
        assertEquals(Res.drawable.container_shortbox_075, imageOf(ContainerKind.SHORT_BOX, 113))
    }

    @Test
    fun testLongBoxUsesItsOwnCapacity() {
        // Then
        assertEquals(Res.drawable.container_longbox_050, imageOf(ContainerKind.LONG_BOX, 150))
        assertEquals(Res.drawable.container_longbox_100, imageOf(ContainerKind.LONG_BOX, 300))
    }

    @Test
    fun testOnlyABoxWithNoComicsLooksEmpty() {
        // Then
        assertEquals(Res.drawable.container_shortbox_000, imageOf(ContainerKind.SHORT_BOX, 0))
        assertEquals(Res.drawable.container_shortbox_005, imageOf(ContainerKind.SHORT_BOX, 1))
        assertEquals(Res.drawable.container_longbox_000, imageOf(ContainerKind.LONG_BOX, 0))
        assertEquals(Res.drawable.container_longbox_005, imageOf(ContainerKind.LONG_BOX, 1))
    }

    @Test
    fun testOnlyAFullOrOverfilledBoxLooksFull() {
        // Then
        assertEquals(Res.drawable.container_shortbox_095, imageOf(ContainerKind.SHORT_BOX, 149))
        assertEquals(Res.drawable.container_shortbox_100, imageOf(ContainerKind.SHORT_BOX, 150))
        assertEquals(Res.drawable.container_shortbox_100, imageOf(ContainerKind.SHORT_BOX, 170))
    }

    @Test
    fun testDividersTakeRoom() {
        // Then: 140 comics fill a 150-comic box with 10 dividers, as its label says
        assertEquals(Res.drawable.container_shortbox_100, imageOf(ContainerKind.SHORT_BOX, 140, dividers = 10))
        assertEquals(Res.drawable.container_shortbox_100, imageOf(ContainerKind.SHORT_BOX, 0, dividers = 150))
    }

    @Test
    fun testStackPicturesAreUnchanged() {
        // Then
        assertEquals(Res.drawable.container_stack_short, imageOf(ContainerKind.STACK, 9))
        assertEquals(Res.drawable.container_stack_medium, imageOf(ContainerKind.STACK, 10))
        assertEquals(Res.drawable.container_stack_tall, imageOf(ContainerKind.STACK, 25))
    }
}
