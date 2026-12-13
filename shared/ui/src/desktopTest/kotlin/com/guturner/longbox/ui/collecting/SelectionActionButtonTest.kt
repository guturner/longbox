package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** #129: the multi-select action is a drop-down, Move by default. */
@OptIn(ExperimentalTestApi::class)
class SelectionActionButtonTest {

    private val actions = mutableListOf<SelectionAction>()

    @Test
    fun testMovesByDefault() = runComposeUiTest {
        // Given
        setContent { SelectionActionButton(selectedCount = 3, actions = SelectionAction.entries, onAction = { actions += it }) }

        // When
        onNodeWithText("Move 3").performClick()

        // Then
        assertEquals(listOf(SelectionAction.MOVE), actions)
    }

    @Test
    fun testDropDownOffersAddToStoryArc() = runComposeUiTest {
        // Given
        setContent { SelectionActionButton(selectedCount = 3, actions = SelectionAction.entries, onAction = { actions += it }) }

        // When
        onNodeWithContentDescription("Choose selection action").performClick()

        // Then
        onNodeWithText("Move").assertIsDisplayed()
        onNodeWithText("Add To Story Arc").assertIsDisplayed()
        assertEquals(emptyList(), actions, "Opening the drop-down runs nothing")
    }

    @Test
    fun testPickingAnActionRunsItAndMakesItCurrent() = runComposeUiTest {
        // Given
        setContent { SelectionActionButton(selectedCount = 3, actions = SelectionAction.entries, onAction = { actions += it }) }

        // When: picked from the drop-down, then the main button pressed again
        onNodeWithContentDescription("Choose selection action").performClick()
        onNodeWithText("Add To Story Arc").performClick()
        onNodeWithText("Add 3 To Story Arc").performClick()

        // Then
        assertEquals(listOf(SelectionAction.ADD_TO_STORY_ARC, SelectionAction.ADD_TO_STORY_ARC), actions)
    }

    @Test
    fun testSwitchingBackToMove() = runComposeUiTest {
        // Given: story arc picked
        setContent { SelectionActionButton(selectedCount = 2, actions = SelectionAction.entries, onAction = { actions += it }) }
        onNodeWithContentDescription("Choose selection action").performClick()
        onNodeWithText("Add To Story Arc").performClick()

        // When
        onNodeWithContentDescription("Choose selection action").performClick()
        onNodeWithText("Move").performClick()

        // Then
        onNodeWithText("Move 2").assertIsDisplayed()
        assertEquals(listOf(SelectionAction.ADD_TO_STORY_ARC, SelectionAction.MOVE), actions)
    }

    @Test
    fun testNoDropDownWithOnlyMove() = runComposeUiTest {
        // Given: story arcs aren't available on this screen
        setContent { SelectionActionButton(selectedCount = 1, actions = listOf(SelectionAction.MOVE), onAction = { actions += it }) }

        // Then
        onNodeWithText("Move 1").assertIsDisplayed()
        onNodeWithContentDescription("Choose selection action").assertDoesNotExist()
    }

    @Test
    fun testButtonLabels() {
        assertEquals("Move 5", SelectionAction.MOVE.buttonLabel(5))
        assertEquals("Add 5 To Story Arc", SelectionAction.ADD_TO_STORY_ARC.buttonLabel(5))
    }

    @Test
    fun testPriceCheckRunsWithoutReplacingTheCurrentAction() = runComposeUiTest {
        // Given
        setContent { SelectionActionButton(selectedCount = 1, actions = SelectionAction.entries, onAction = { actions += it }) }

        // When
        onNodeWithContentDescription("Choose selection action").performClick()
        onNodeWithText("Price Check").performClick()

        // Then: it ran once, and the main button still moves
        assertEquals(listOf(SelectionAction.PRICE_CHECK), actions)
        onNodeWithText("Move 1").assertIsDisplayed()
    }

    @Test
    fun testThePickedActionOutlivesTheButtonForTheNextBatch() = runComposeUiTest {
        // Given: the screen keeps the pick, and Add To Story Arc is picked for the first batch (FIX-94)
        val picked = mutableStateOf(SelectionAction.MOVE)
        var selectedCount by mutableStateOf(3)
        setContent {
            if (selectedCount > 0) {
                SelectionActionButton(selectedCount = selectedCount, actions = SelectionAction.entries, onAction = { actions += it }, picked = picked)
            }
        }
        onNodeWithContentDescription("Choose selection action").performClick()
        onNodeWithText("Add To Story Arc").performClick()

        // When: the finished batch lets go of its comics, taking the button with it, and a second batch is picked
        selectedCount = 0
        waitForIdle()
        selectedCount = 2

        // Then: one tap tags the second batch too
        onNodeWithText("Add 2 To Story Arc").performClick()
        assertEquals(listOf(SelectionAction.ADD_TO_STORY_ARC, SelectionAction.ADD_TO_STORY_ARC), actions)
        assertEquals(SelectionAction.ADD_TO_STORY_ARC, picked.value)
    }
}
