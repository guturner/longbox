package com.guturner.longbox.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class WindowTitleBarTest {
    private class FakeWindowControls : WindowControls {
        override var isMaximized by mutableStateOf(false)
        val calls = mutableListOf<String>()

        override fun minimize() {
            calls += "minimize"
        }

        override fun toggleMaximize() {
            calls += "toggleMaximize"
            isMaximized = !isMaximized
        }

        override fun close() {
            calls += "close"
        }
    }

    private val controls = FakeWindowControls()

    @Test
    fun testMinimizeButtonMinimizesTheWindow() = runComposeUiTest {
        // Given
        setContent { WindowTitleBar(controls) }

        // When
        onNodeWithContentDescription("Minimize").performClick()

        // Then
        assertEquals(listOf("minimize"), controls.calls)
    }

    @Test
    fun testMaximizeButtonBecomesRestoreOnceMaximized() = runComposeUiTest {
        // Given
        setContent { WindowTitleBar(controls) }

        // When
        onNodeWithContentDescription("Maximize").performClick()

        // Then
        assertEquals(listOf("toggleMaximize"), controls.calls)
        onNodeWithContentDescription("Restore").assertIsDisplayed()
    }

    @Test
    fun testRestoreButtonReturnsToMaximize() = runComposeUiTest {
        // Given
        controls.isMaximized = true
        setContent { WindowTitleBar(controls) }

        // When
        onNodeWithContentDescription("Restore").performClick()

        // Then
        assertEquals(listOf("toggleMaximize"), controls.calls)
        onNodeWithContentDescription("Maximize").assertIsDisplayed()
    }

    @Test
    fun testCloseButtonClosesTheWindow() = runComposeUiTest {
        // Given
        setContent { WindowTitleBar(controls) }

        // When
        onNodeWithContentDescription("Close").performClick()

        // Then
        assertEquals(listOf("close"), controls.calls)
    }

    @Test
    fun testHoveringButtonsChangesNothingButTheirLook() = runComposeUiTest {
        // Given
        setContent { WindowTitleBar(controls) }

        // When — hover the close button (turns red) and an ordinary one (subtle tint)
        onNodeWithContentDescription("Close").performMouseInput { moveTo(center) }
        onNodeWithContentDescription("Minimize").performMouseInput { moveTo(center) }

        // Then
        assertEquals(emptyList<String>(), controls.calls)
        onNodeWithContentDescription("Close").assertIsDisplayed()
        onNodeWithContentDescription("Minimize").assertIsDisplayed()
    }

    @Test
    fun testFrameShowsTheTitleBarAboveContentWhenThePlatformHasWindowControls() = runComposeUiTest {
        // When
        setContent { WindowFrame(controls) { Text("Shelves") } }

        // Then
        onNodeWithContentDescription("Minimize").assertIsDisplayed()
        onNodeWithContentDescription("Close").assertIsDisplayed()
        onNodeWithText("Shelves").assertIsDisplayed()
    }

    @Test
    fun testFrameShowsNoWindowButtonsWithoutWindowControls() = runComposeUiTest {
        // When — Android and web have no window controls
        setContent { WindowFrame(controls = null) { Text("Shelves") } }

        // Then
        onNodeWithContentDescription("Minimize").assertDoesNotExist()
        onNodeWithContentDescription("Maximize").assertDoesNotExist()
        onNodeWithContentDescription("Close").assertDoesNotExist()
        onNodeWithText("Shelves").assertIsDisplayed()
    }
}
