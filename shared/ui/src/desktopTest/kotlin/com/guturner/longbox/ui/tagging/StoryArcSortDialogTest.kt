package com.guturner.longbox.ui.tagging

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** FIX-98: the arcs list sorts one level deep, by name or alias, either way round. */
@OptIn(ExperimentalTestApi::class)
class StoryArcSortDialogTest {

    private val applied = mutableListOf<UserStoryArcSort>()
    private var dismissed = false

    @Test
    fun testItOpensOnTheCurrentSort() = runComposeUiTest {
        // Given
        setContent { StoryArcSortDialog(UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false), { applied += it }, { dismissed = true }) }

        // Then
        onNodeWithText("Sort arcs").assertIsDisplayed()
        onNodeWithText("Name").assertIsDisplayed()
        onNodeWithText("↓ Desc").assertIsDisplayed()
    }

    @Test
    fun testChoosingAFieldAndDirectionThenApplying() = runComposeUiTest {
        // Given
        setContent { StoryArcSortDialog(UserStoryArcSort.DEFAULT, { applied += it }, { dismissed = true }) }

        // When
        onNodeWithText("Alias").performClick()
        onNodeWithText("Name").performClick()
        onNodeWithText("↑ Asc").performClick()
        onNodeWithText("Apply").performClick()

        // Then
        assertEquals(listOf(UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false)), applied)
    }

    @Test
    fun testResetGoesBackToTheDefault() = runComposeUiTest {
        // Given
        setContent { StoryArcSortDialog(UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false), { applied += it }, { dismissed = true }) }

        // When
        onNodeWithText("Reset").performClick()

        // Then
        assertEquals(listOf(UserStoryArcSort.DEFAULT), applied)
    }

    @Test
    fun testCancelChangesNothing() = runComposeUiTest {
        // Given
        setContent { StoryArcSortDialog(UserStoryArcSort.DEFAULT, { applied += it }, { dismissed = true }) }

        // When
        onNodeWithText("↑ Asc").performClick()
        onNodeWithText("Cancel").performClick()

        // Then
        assertTrue(dismissed)
        assertTrue(applied.isEmpty())
    }

    @Test
    fun testByAliasSaysWhereArcsWithoutOneGo() = runComposeUiTest {
        // Given
        setContent { StoryArcSortDialog(UserStoryArcSort.DEFAULT, { applied += it }, { dismissed = true }) }

        // Then
        onNodeWithText("Arcs without an alias go by their name.").assertIsDisplayed()
    }
}
