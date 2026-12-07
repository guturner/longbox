package com.guturner.longbox.ui.sorting

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.presentation.sorting.search.SearchResult
import com.guturner.longbox.presentation.sorting.states.SearchState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** FEAT-35: the search bar above the shelves. */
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
}
