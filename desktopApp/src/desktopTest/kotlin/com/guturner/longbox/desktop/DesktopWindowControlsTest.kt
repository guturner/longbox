package com.guturner.longbox.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopWindowControlsTest {
    private val state = WindowState(placement = WindowPlacement.Floating)
    private var closes = 0
    private var dragAreaUsed = false
    private val controls = DesktopWindowControls(
        state = state,
        onClose = { closes++ },
        dragArea = { modifier, content ->
            dragAreaUsed = true
            Box(modifier) { content() }
        },
    )

    @Test
    fun testMinimizeMinimizesTheWindow() {
        // When
        controls.minimize()

        // Then
        assertTrue(state.isMinimized)
    }

    @Test
    fun testToggleMaximizeMaximizesAFloatingWindow() {
        // When
        controls.toggleMaximize()

        // Then
        assertEquals(WindowPlacement.Maximized, state.placement)
        assertTrue(controls.isMaximized)
    }

    @Test
    fun testToggleMaximizeRestoresAMaximizedWindow() {
        // Given
        state.placement = WindowPlacement.Maximized

        // When
        controls.toggleMaximize()

        // Then
        assertEquals(WindowPlacement.Floating, state.placement)
        assertFalse(controls.isMaximized)
    }

    @Test
    fun testFullscreenCountsAsNotMaximized() {
        // Given
        state.placement = WindowPlacement.Fullscreen

        // Then
        assertFalse(controls.isMaximized)
    }

    @Test
    fun testCloseRunsTheShellsClose() {
        // When
        controls.close()

        // Then
        assertEquals(1, closes)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun testDragAreaUsesTheWindowsDraggableWrapper() = runComposeUiTest {
        // When
        setContent { controls.DragArea(Modifier) { Text("Title bar") } }

        // Then
        assertTrue(dragAreaUsed)
        onNodeWithText("Title bar").assertIsDisplayed()
    }
}
