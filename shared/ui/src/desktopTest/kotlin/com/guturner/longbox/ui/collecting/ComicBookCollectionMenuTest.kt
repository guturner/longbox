package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ComicBookCollectionMenuTest {

    /** Every menu callback, in order. */
    private val calls = mutableListOf<String>()

    private fun menu(
        showStoryArcs: Boolean,
        hasUnresolved: Boolean = false,
    ) = @Composable {
        ComicBookCollectionMenu(
            expanded = true,
            showStoryArcs = showStoryArcs,
            hasUnresolved = hasUnresolved,
            onDismiss = { calls += "dismiss" },
            onAddManually = { calls += "manual" },
            onBrowseArcs = { calls += "arcs" },
            onRemoveAllUnresolved = { calls += "unresolved" },
        )
    }

    @Test
    fun testStoryArcsOpensArcsOnShowAllComics() = runComposeUiTest {
        // Given
        setContent(menu(showStoryArcs = true))

        // When
        onNodeWithText("Story Arcs").performClick()

        // Then
        assertEquals(listOf("dismiss", "arcs"), calls)
    }

    @Test
    fun testStoryArcsHiddenInsideAContainer() = runComposeUiTest {
        // Given
        setContent(menu(showStoryArcs = false))

        // Then
        onNodeWithText("Manual UPC Lookup").assertIsDisplayed()
        onNodeWithText("Story Arcs").assertDoesNotExist()
    }

    @Test
    fun testOldArcLabelIsGone() = runComposeUiTest {
        // Given
        setContent(menu(showStoryArcs = true))

        // Then
        onNodeWithText("Browse by arc / event").assertDoesNotExist()
    }

    @Test
    fun testRemoveAllUnresolvedOnlyWhenThereAreUnresolved() = runComposeUiTest {
        // Given
        setContent(menu(showStoryArcs = false, hasUnresolved = true))

        // When
        onNodeWithText("Remove all unresolved").performClick()

        // Then
        assertEquals(listOf("dismiss", "unresolved"), calls)
    }
}
