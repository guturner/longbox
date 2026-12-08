package com.guturner.longbox.ui.sorting

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.presentation.sorting.search.SearchResult
import com.guturner.longbox.presentation.sorting.search.SearchSuggestion
import com.guturner.longbox.presentation.sorting.states.SearchState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** FEAT-35: the search bar above the shelves; FIX-77: picking its suggestions by mouse and keyboard. */
@OptIn(ExperimentalTestApi::class)
class ShelfSearchTest {

    private val box = ContainerId("box")
    private val other = ContainerId("other")

    @Test
    fun testTheSummarySaysWhereTheMatchesAre() {
        // Given
        val search = SearchState(text = "batman", result = SearchResult(5, mapOf(box to 3, other to 1, null to 1)))

        // Then
        assertEquals("5 comics in 2 containers · 1 not in a container", searchSummary(search))
    }

    @Test
    fun testTheSummaryForOneMatch() {
        // Then
        assertEquals("1 comic in 1 container", searchSummary(SearchState(result = SearchResult(1, mapOf(box to 1)))))
        assertEquals("No comics match", searchSummary(SearchState(result = SearchResult(0, emptyMap()))))
    }

    @Test
    fun testTheSummaryShowsAProblemInstead() {
        // Then
        assertEquals("needs a number", searchSummary(SearchState(problem = "needs a number")))
        assertNull(searchSummary(SearchState()))
    }

    @Test
    fun testTheScanButtonShowsWithACamera() = runComposeUiTest {
        // Given
        var scans = 0
        setContent { ShelfSearchBar(initialText = "", search = SearchState(), onTextChange = {}, onScan = { scans++ }) }

        // When
        onNodeWithContentDescription("Scan to search").performClick()

        // Then
        assertEquals(1, scans)
    }

    @Test
    fun testNoScanButtonWithoutACamera() = runComposeUiTest {
        // Given
        setContent { ShelfSearchBar(initialText = "", search = SearchState(), onTextChange = {}, onScan = null) }

        // Then
        onNodeWithContentDescription("Scan to search").assertDoesNotExist()
    }

    @Test
    fun testTheBarStartsWithAScannedBarcode() = runComposeUiTest {
        // Given: back from scanning on the shelves
        setContent {
            ShelfSearchBar(initialText = "barcode = 75960609558200111", search = SearchState(text = "barcode = 75960609558200111"), onTextChange = {
            }, onScan = null)
        }

        // Then
        onNodeWithText("barcode = 75960609558200111").assertIsDisplayed()
    }

    @Test
    fun testClickingASuggestionBuildsTheQuery() = runComposeUiTest {
        // Given: the bar selected, showing suggestions
        val texts = barWithSuggestions()
        onNode(hasSetTextAction()).performClick()

        // When: clicked with the mouse, which on desktop and web moves focus onto the suggestion first
        onNodeWithText("TITLE").performClick()

        // Then: picked, and back to typing
        assertEquals(listOf("title = "), texts)
        onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun testTabGoesFromTheQueryToTheFirstSuggestion() = runComposeUiTest {
        // Given
        barWithSuggestions()
        onNode(hasSetTextAction()).performClick()

        // When
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Tab) }

        // Then: past the clear and scan buttons
        onNodeWithText("TITLE").assertIsFocused()
    }

    @Test
    fun testShiftTabFromTheFirstSuggestionGoesBackToTheQuery() = runComposeUiTest {
        // Given
        barWithSuggestions()
        onNode(hasSetTextAction()).performClick()
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Tab) }

        // When
        onNodeWithText("TITLE").performKeyInput {
            withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) }
        }

        // Then
        onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun testArrowKeysStepThroughTheSuggestions() = runComposeUiTest {
        // Given: on the first suggestion, by the down arrow
        barWithSuggestions()
        onNode(hasSetTextAction()).performClick()
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithText("TITLE").assertIsFocused()

        // When / Then: right to the next…
        onNodeWithText("TITLE").performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithText("WRITER").assertIsFocused()

        // …right again stays on the last…
        onNodeWithText("WRITER").performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithText("WRITER").assertIsFocused()

        // …left back, and left from the first returns to the query
        onNodeWithText("WRITER").performKeyInput { pressKey(Key.DirectionLeft) }
        onNodeWithText("TITLE").assertIsFocused()
        onNodeWithText("TITLE").performKeyInput { pressKey(Key.DirectionLeft) }
        onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun testEscapeFromASuggestionGoesBackToTheQuery() = runComposeUiTest {
        // Given
        barWithSuggestions()
        onNode(hasSetTextAction()).performClick()
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.DirectionDown) }

        // When
        onNodeWithText("TITLE").performKeyInput { pressKey(Key.Escape) }

        // Then
        onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun testEnterPicksTheFocusedSuggestion() = runComposeUiTest {
        // Given: on the second suggestion
        val texts = barWithSuggestions()
        onNode(hasSetTextAction()).performClick()
        onNode(hasSetTextAction()).performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithText("TITLE").performKeyInput { pressKey(Key.DirectionRight) }

        // When
        onNodeWithText("WRITER").performKeyInput { pressKey(Key.Enter) }

        // Then
        assertEquals(listOf("writer = "), texts)
        onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun testSuggestionsOnlyWhileTheBarIsSelected() = runComposeUiTest {
        // Given / When: not selected
        barWithSuggestions()

        // Then
        onNodeWithText("TITLE").assertDoesNotExist()
    }

    /** The bar with two suggestions; returns every text it reports, in order. */
    private fun ComposeUiTest.barWithSuggestions(): List<String> {
        val texts = mutableListOf<String>()
        val search = SearchState(suggestions = listOf(SearchSuggestion("TITLE", "title = "), SearchSuggestion("WRITER", "writer = ")))
        setContent { ShelfSearchBar(initialText = "", search = search, onTextChange = { texts += it }, onScan = {}) }
        return texts
    }
}
