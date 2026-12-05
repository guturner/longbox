package com.guturner.longbox.ui.pulling

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PullListEditorTest {

    private val marvel = PullListEntry.ByPublisher("Marvel", listOf(SeriesExclusion(ComicBookSeriesId(20), "X-Men (2024)")))
    private val batmanRun = PullListEntry.BySeries(ComicBookSeriesId(10), "Batman (2016)", "DC Comics", fromIssue = "125", toIssue = "150")

    @Test
    fun testEntriesAreListedReadably() = runComposeUiTest {
        // When
        setContent { PullListEditor(listOf(marvel, batmanRun), onAdd = {}, onRemove = {}, onIncludeAgain = { _, _ -> }, onClose = {}) }

        // Then
        onNodeWithText("Edit pull list").assertIsDisplayed()
        onNodeWithText("Marvel · except X-Men (2024)").assertIsDisplayed()
        onNodeWithText("Batman (2016) (DC Comics) · #125–#150").assertIsDisplayed()
    }

    @Test
    fun testRemoveRemovesThatEntry() = runComposeUiTest {
        // Given
        val removed = mutableListOf<PullListEntry>()
        setContent { PullListEditor(listOf(marvel, batmanRun), onAdd = {}, onRemove = { removed += it }, onIncludeAgain = { _, _ -> }, onClose = {}) }

        // When
        onNodeWithContentDescription("Remove Batman (2016) (DC Comics) · #125–#150").performClick()

        // Then
        assertEquals(listOf<PullListEntry>(batmanRun), removed)
    }

    @Test
    fun testPlusOpensTheBuilder() = runComposeUiTest {
        // Given
        var added = false
        setContent { PullListEditor(emptyList(), onAdd = { added = true }, onRemove = {}, onIncludeAgain = { _, _ -> }, onClose = {}) }

        // When
        onNodeWithText("Nothing on your pull list yet.\nTap + to add a publisher or a title.").assertIsDisplayed()
        onNodeWithContentDescription("Add to pull list").performClick()

        // Then
        assertTrue(added)
    }

    @Test
    fun testCloseClosesTheEditor() = runComposeUiTest {
        // Given
        var closed = false
        setContent { PullListEditor(emptyList(), onAdd = {}, onRemove = {}, onIncludeAgain = { _, _ -> }, onClose = { closed = true }) }

        // When
        onNodeWithContentDescription("Close").performClick()

        // Then
        assertTrue(closed)
    }

    @Test
    fun testExclusionsListsLeftOutTitlesWithTheirPublisher() = runComposeUiTest {
        // Given
        setContent { PullListEditor(listOf(marvel, batmanRun), onAdd = {}, onRemove = {}, onIncludeAgain = { _, _ -> }, onClose = {}) }

        // When
        onNodeWithText("Exclusions").performClick()

        // Then: the excluded title, not the pulls, and no + to add
        onNodeWithText("X-Men (2024)").assertIsDisplayed()
        onNodeWithText("Marvel").assertIsDisplayed()
        onNodeWithText("Batman (2016) (DC Comics) · #125–#150").assertDoesNotExist()
        onNodeWithContentDescription("Add to pull list").assertDoesNotExist()
    }

    @Test
    fun testIncludeBringsAnExcludedTitleBack() = runComposeUiTest {
        // Given
        val included = mutableListOf<Pair<PullListEntry.ByPublisher, SeriesExclusion>>()
        setContent { PullListEditor(listOf(marvel), onAdd = {}, onRemove = {}, onIncludeAgain = { e, x -> included += e to x }, onClose = {}) }
        onNodeWithText("Exclusions").performClick()

        // When
        onNodeWithText("Include").performClick()

        // Then
        assertEquals(listOf(marvel to marvel.excludedSeries.single()), included)
    }

    @Test
    fun testExclusionsExplainHowToAddOne() = runComposeUiTest {
        // Given
        setContent { PullListEditor(listOf(batmanRun), onAdd = {}, onRemove = {}, onIncludeAgain = { _, _ -> }, onClose = {}) }

        // When
        onNodeWithText("Exclusions").performClick()
        onNodeWithText("Pulls").performClick()
        onNodeWithText("Exclusions").performClick()

        // Then
        onNodeWithText("No exclusions.", substring = true).assertIsDisplayed()
    }
}
