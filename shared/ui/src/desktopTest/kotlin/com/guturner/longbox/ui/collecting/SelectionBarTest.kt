package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FIX-92: Deselect All, where the floating selection button can't cover it. */
@OptIn(ExperimentalTestApi::class)
class SelectionBarTest {

    @Test
    fun testDeselectAllRunsOnce() = runComposeUiTest {
        // Given
        var deselected = 0
        setContent { SelectionBar(selectedCount = 4, onDeselectAll = { deselected++ }) }

        // When
        onNodeWithText("Deselect All").performClick()

        // Then
        assertEquals(1, deselected)
    }

    @Test
    fun testShowsHowManyAreSelected() = runComposeUiTest {
        // Given
        setContent { SelectionBar(selectedCount = 4, onDeselectAll = {}) }

        // Then
        onNodeWithText("4 selected").assertIsDisplayed()
    }

    @Test
    fun testTheFloatingButtonSitsAboveTheBarNotOverIt() = runComposeUiTest {
        // Given: a phone-wide screen laid out like the library's, with its widest selection button
        setContent {
            Box(Modifier.size(width = 360.dp, height = 640.dp)) {
                Scaffold(
                    bottomBar = { SelectionBar(selectedCount = 12, onDeselectAll = {}) },
                    floatingActionButton = {
                        SelectionActionButton(12, SelectionAction.entries, {}, picked = mutableStateOf(SelectionAction.ADD_TO_STORY_ARC))
                    },
                ) {}
            }
        }

        // Then: Deselect All and the count are both below the button, where it can't cover them
        val button = onNodeWithText("Add 12 To Story Arc").getBoundsInRoot()
        val deselectAll = onNodeWithText("Deselect All").getBoundsInRoot()
        val count = onNodeWithText("12 selected").getBoundsInRoot()
        assertTrue(deselectAll.top >= button.bottom, "Deselect All starts at ${deselectAll.top}, the button ends at ${button.bottom}")
        assertTrue(count.top >= button.bottom, "the count starts at ${count.top}, the button ends at ${button.bottom}")
    }
}
