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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.presentation.sorting.states.CollectionTimeline
import com.guturner.longbox.ui.LongboxRainbow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class TimelineScrollbarTest {

    /** Batman, Dark Knight and Two-Face, 40 comics each: B, D and T segments. */
    private val titles = CollectionTimeline(ComicBookCollectionSortField.TITLE, List(120) { listOf("B", "D", "T")[it / 40] })

    /** Issues #5 to #297, one comic each. */
    private val issues = CollectionTimeline(ComicBookCollectionSortField.ISSUE_NUMBER, List(120) { (5 + it * 2).toString() } + "297")

    /** Every segment start the bar has reported, in order. */
    private val reported = mutableListOf<SegmentStart?>()

    @Test
    fun testThumbFollowsTheFirstVisibleComic() {
        assertEquals(0f, thumbFraction(0, 101))
        assertEquals(0.5f, thumbFraction(50, 101))
        assertEquals(1f, thumbFraction(100, 101))
        assertEquals(1f, thumbFraction(500, 101))
        assertEquals(0f, thumbFraction(0, 1))
    }

    @Test
    fun testTheTrackMapsStraightOntoTheComics() {
        assertEquals(0, timelineTarget(0f, 121))
        assertEquals(60, timelineTarget(0.5f, 121))
        assertEquals(120, timelineTarget(1f, 121))
        assertEquals(0, timelineTarget(-1f, 121))
        assertEquals(120, timelineTarget(2f, 121))
        assertEquals(0, timelineTarget(0.5f, 0))
    }

    @Test
    fun testEachSegmentIsAsTallAsItsShareOfTheComics() {
        assertEquals(0f to 1f / 3, segmentSpan(titles.sections[0].index, titles.endOf(0), 120))
        assertEquals(1f / 3 to 2f / 3, segmentSpan(titles.sections[1].index, titles.endOf(1), 120))
        assertEquals(2f / 3 to 1f, segmentSpan(titles.sections[2].index, titles.endOf(2), 120))
        assertEquals(0f to 0f, segmentSpan(0, 0, 0))
    }

    @Test
    fun testTheSegmentLabelSitsByItsSegmentButStaysOnTheTrack() {
        assertEquals(84.dp, segmentLabelTop(200.dp, 0.5f))
        assertEquals(0.dp, segmentLabelTop(200.dp, 0f))
        assertEquals(168.dp, segmentLabelTop(200.dp, 1f))
        assertEquals(0.dp, segmentLabelTop(20.dp, 0.5f))
    }

    @Test
    fun testSegmentsRunThroughTheRainbowAndRoundAgain() {
        assertEquals(LongboxRainbow[0], timelineSegmentColor(0))
        assertEquals(LongboxRainbow[2], timelineSegmentColor(2))
        assertEquals(LongboxRainbow[0], timelineSegmentColor(LongboxRainbow.size))
    }

    private fun ComposeUiTest.showGrid(timeline: CollectionTimeline?): () -> LazyGridState {
        lateinit var state: LazyGridState
        mainClock.autoAdvance = false
        val count = timeline?.labels?.size ?: 120
        setContent {
            state = rememberLazyGridState()
            Box(Modifier.size(width = 400.dp, height = 600.dp)) {
                LazyVerticalGrid(GridCells.Fixed(2), state = state, modifier = Modifier.fillMaxSize().testTag("grid")) {
                    items(count) { Text("Comic $it", Modifier.height(100.dp)) }
                }
                TimelineScrollbar(
                    gridState = state,
                    itemCount = count,
                    timeline = timeline,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    onSegmentStartChange = { reported += it },
                )
            }
        }
        return { state }
    }

    @Test
    fun testHiddenUntilTheGridScrolls() = runComposeUiTest {
        // Given
        showGrid(titles)
        mainClock.advanceTimeBy(100)

        // Then
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).assertDoesNotExist()
        assertNull(reported.lastOrNull())
    }

    @Test
    fun testShowsTheSegmentItsInAndItsFirstComicThenFades() = runComposeUiTest {
        // Given
        val state = showGrid(titles)

        // When
        onNodeWithTag("grid").performTouchInput { swipeUp() }
        mainClock.advanceTimeBy(500)

        // Then: the segment the grid is in, by its letter, with its first comic in its color
        val first = state().firstVisibleItemIndex
        val ordinal = assertNotNull(titles.sectionAt(first))
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).assertIsDisplayed()
        onNodeWithTag(TIMELINE_SEGMENT_LABEL_TAG).assertIsDisplayed().assertTextEquals(titles.labelAt(first)!!)
        assertEquals(SegmentStart(titles.sections[ordinal].index, timelineSegmentColor(ordinal)), reported.last())

        // When: well after the grid stops
        mainClock.advanceTimeBy(TIMELINE_FADE_DELAY_MS + 3_000)

        // Then
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).assertDoesNotExist()
        assertNull(reported.last())
    }

    @Test
    fun testARangeShowsTheValueItsAt() = runComposeUiTest {
        // Given
        val state = showGrid(issues)

        // When
        onNodeWithTag("grid").performTouchInput { swipeUp() }
        mainClock.advanceTimeBy(500)

        // Then
        onNodeWithTag(TIMELINE_SEGMENT_LABEL_TAG).assertTextEquals(issues.labelAt(state().firstVisibleItemIndex)!!)
    }

    @Test
    fun testNoSegmentLabelWithoutATimeline() = runComposeUiTest {
        // Given
        showGrid(null)

        // When
        onNodeWithTag("grid").performTouchInput { swipeUp() }
        mainClock.advanceTimeBy(500)

        // Then
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).assertIsDisplayed()
        onNodeWithTag(TIMELINE_SEGMENT_LABEL_TAG).assertDoesNotExist()
        assertNull(reported.lastOrNull())
    }

    @Test
    fun testNotOfferedForFewerThanTwentyComics() = runComposeUiTest {
        // Given: 19 comics, still more than a screen of them
        showGrid(CollectionTimeline(ComicBookCollectionSortField.TITLE, List(TIMELINE_MIN_COMICS - 1) { "B" }))

        // When
        onNodeWithTag("grid").performTouchInput { swipeUp() }
        mainClock.advanceTimeBy(500)

        // Then
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).assertDoesNotExist()
        assertNull(reported.lastOrNull())
    }

    @Test
    fun testOfferedFromTwentyComics() = runComposeUiTest {
        // Given
        showGrid(CollectionTimeline(ComicBookCollectionSortField.TITLE, List(TIMELINE_MIN_COMICS) { "B" }))

        // When
        onNodeWithTag("grid").performTouchInput { swipeUp() }
        mainClock.advanceTimeBy(500)

        // Then
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).assertIsDisplayed()
        assertEquals(20, TIMELINE_MIN_COMICS)
    }

    @Test
    fun testDraggingTheBarGoesThroughTheLibrary() = runComposeUiTest {
        // Given: the bar shows once the grid moves
        val grid = showGrid(titles)
        onNodeWithTag("grid").performTouchInput {
            down(center)
            moveBy(Offset(0f, -100f))
        }
        mainClock.advanceTimeBy(500)
        onNodeWithTag("grid").performTouchInput { up() }

        // When: dragged from the top to the bottom of the track
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).performTouchInput {
            down(topCenter)
            repeat(10) { moveBy(Offset(0f, height / 10f)) }
        }
        mainClock.advanceTimeBy(500)

        // Then: at the end, in the last segment, while the finger's still down
        assertFalse(grid().canScrollForward)
        onNodeWithTag(TIMELINE_SEGMENT_LABEL_TAG).assertTextEquals("T")
        onNodeWithTag(TIMELINE_SCROLLBAR_TAG).performTouchInput { up() }
    }
}
