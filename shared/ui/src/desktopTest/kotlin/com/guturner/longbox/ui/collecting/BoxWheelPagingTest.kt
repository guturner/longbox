package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The mouse wheel flips through the box view on desktop and web (FIX-89). */
@OptIn(ExperimentalTestApi::class)
class BoxWheelPagingTest {

    private val steps = mutableListOf<Int>()

    private fun ComposeUiTest.showBox() {
        setContent { Box(Modifier.size(400.dp).testTag("box").boxWheelPaging { steps += it }) }
    }

    @Test
    fun testWheelDownIsTheNextComicAndUpTheOneBefore() {
        // Then
        assertEquals(1, BoxWheelStepper().wheel(0f, 1f, atMillis = 0))
        assertEquals(-1, BoxWheelStepper().wheel(0f, -1f, atMillis = 0))
        assertNull(BoxWheelStepper().wheel(0f, 0f, atMillis = 0))
    }

    @Test
    fun testASidewaysSwipeCountsWhenItsTheLarger() {
        // Then: a trackpad swiped left or right, with a little vertical drift
        assertEquals(1, BoxWheelStepper().wheel(3f, -0.5f, atMillis = 0))
        assertEquals(-1, BoxWheelStepper().wheel(-3f, 0.5f, atMillis = 0))
    }

    @Test
    fun testOneWheelTurnIsOneComic() {
        // Given: a wheel or trackpad sends a burst of events for one turn
        val stepper = BoxWheelStepper()

        // When
        val taken = listOf(0L, 16L, 32L, 200L).map { stepper.wheel(0f, 1f, atMillis = it) }

        // Then
        assertEquals(listOf(1, null, null, 1), taken)
    }

    @Test
    fun testTurningTheWheelPagesTheBox() = runComposeUiTest {
        // Given
        showBox()

        // When: down a notch, then up two, a moment apart
        onNodeWithTag("box").performMouseInput {
            scroll(1f)
            advanceEventTime(200)
            scroll(-1f)
            advanceEventTime(200)
            scroll(-1f)
        }

        // Then
        assertEquals(listOf(1, -1, -1), steps)
    }

    @Test
    fun testAHorizontalWheelPagesTheBox() = runComposeUiTest {
        // Given
        showBox()

        // When
        onNodeWithTag("box").performMouseInput { scroll(1f, ScrollWheel.Horizontal) }

        // Then
        assertEquals(listOf(1), steps)
    }

    @Test
    fun testASwipeIsLeftToThePager() = runComposeUiTest {
        // Given
        showBox()

        // When: touch still swipes through the box as before
        onNodeWithTag("box").performTouchInput { swipeLeft() }

        // Then
        assertEquals(emptyList<Int>(), steps)
    }
}
