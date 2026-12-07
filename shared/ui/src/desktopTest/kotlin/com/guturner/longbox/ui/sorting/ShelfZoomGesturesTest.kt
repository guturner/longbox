package com.guturner.longbox.ui.sorting

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ShelfZoomGesturesTest {

    private val steps = mutableListOf<ZoomStep>()

    private fun ComposeUiTest.showShelves() {
        setContent { Box(Modifier.size(400.dp).testTag("shelves").shelfZoomGestures { steps += it }) }
    }

    @Test
    fun testPinchingApartZoomsIn() = runComposeUiTest {
        // Given
        showShelves()

        // When
        onNodeWithTag("shelves").performTouchInput {
            pinch(center - Offset(20f, 0f), center - Offset(150f, 0f), center + Offset(20f, 0f), center + Offset(150f, 0f))
        }

        // Then
        assertTrue(steps.isNotEmpty())
        assertTrue(steps.all { it == ZoomStep.IN })
    }

    @Test
    fun testPinchingTogetherZoomsOut() = runComposeUiTest {
        // Given
        showShelves()

        // When
        onNodeWithTag("shelves").performTouchInput {
            pinch(center - Offset(150f, 0f), center - Offset(20f, 0f), center + Offset(150f, 0f), center + Offset(20f, 0f))
        }

        // Then
        assertTrue(steps.isNotEmpty())
        assertTrue(steps.all { it == ZoomStep.OUT })
    }

    @Test
    fun testAPlainWheelTurnDoesNotZoom() = runComposeUiTest {
        // Given
        showShelves()

        // When: without Ctrl, the wheel is left to scroll the shelves
        onNodeWithTag("shelves").performMouseInput { scroll(-3f) }

        // Then
        assertEquals(emptyList<ZoomStep>(), steps)
    }
}
