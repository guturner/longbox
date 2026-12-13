package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.presentation.sorting.timeline.CollectionTimeline
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class TimelineScrollbarTest {

    /** A–C titles, 40 comics each: three letters to jump between. */
    private val letters = CollectionTimeline(ComicBookCollectionSortField.TITLE, List(120) { listOf("A", "B", "C")[it / 40] })

    /** Issues #5 to #297. */
    private val issues = CollectionTimeline(ComicBookCollectionSortField.ISSUE_NUMBER, List(120) { (5 + it * 2).toString() } + "297")

    @Test
    fun testThumbFollowsTheFirstVisibleComic() {
        assertEquals(0f, thumbFraction(0, 101))
        assertEquals(0.5f, thumbFraction(50, 101))
        assertEquals(1f, thumbFraction(100, 101))
        assertEquals(1f, thumbFraction(500, 101))
        assertEquals(0f, thumbFraction(0, 1))
    }

    @Test
    fun testLettersSplitTheTrackEvenlyAndLandOnTheirFirstComic() {
        assertEquals(0, timelineTarget(0f, 120, letters))
        assertEquals(40, timelineTarget(0.4f, 120, letters))
        assertEquals(80, timelineTarget(0.9f, 120, letters))
        assertEquals(80, timelineTarget(1f, 120, letters))
        assertEquals(0, timelineTarget(-1f, 120, letters))
    }

    @Test
    fun testARangeOrNoTimelineMapsStraightOntoTheComics() {
        assertEquals(0, timelineTarget(0f, 121, issues))
        assertEquals(60, timelineTarget(0.5f, 121, issues))
        assertEquals(120, timelineTarget(1f, 121, issues))
        assertEquals(50, timelineTarget(0.5f, 101, null))
        assertEquals(0, timelineTarget(0.5f, 0, null))
    }

    private fun ComposeUiTest.showGrid(timeline: CollectionTimeline?): LazyGridState {
        lateinit var state: LazyGridState
        mainClock.autoAdvance = false
        setContent {
            state = rememberLazyGridState()
            Box(Modifier.size(width = 400.dp, height = 600.dp)) {
                LazyVerticalGrid(GridCells.Fixed(2), state = state, modifier = Modifier.fillMaxSize().testTag("grid")) {
                    items(timeline?.labels?.size ?: 120) { Text("Comic $it", Modifier.height(100.dp)) }
                }
                TimelineScrollbar(state, timeline?.labels?.size ?: 120, timeline, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
        return state
    }

    @Test
    fun testHiddenUntilTheGridScrolls() = runComposeUiTest {
        // Given
        showGrid(letters)
        mainClock.advanceTimeBy(100)

        // Then
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).assertDoesNotExist()
    }

    @Test
    fun testShowsTheLettersWhileScrollingThenFades() = runComposeUiTest {
        // Given
        showGrid(letters)

        // When
        onNodeWithTag("grid").performTouchInput { swipeUp() }
        mainClock.advanceTimeBy(500)

        // Then
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).assertIsDisplayed()
        onNodeWithText("A").assertIsDisplayed()
        onNodeWithText("C").assertIsDisplayed()

        // When: well after the grid stops
        mainClock.advanceTimeBy(TIMELINE_FADE_DELAY_MS + 3_000)

        // Then
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).assertDoesNotExist()
    }

    @Test
    fun testShowsTheRangesEndsWhileScrolling() = runComposeUiTest {
        // Given
        showGrid(issues)

        // When
        onNodeWithTag("grid").performTouchInput { swipeUp() }
        mainClock.advanceTimeBy(500)

        // Then
        onNodeWithText("5").assertIsDisplayed()
        onNodeWithText("297").assertIsDisplayed()
    }
}
