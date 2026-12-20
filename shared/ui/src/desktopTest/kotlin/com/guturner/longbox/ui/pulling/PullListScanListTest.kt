package com.guturner.longbox.ui.pulling

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.presentation.pulling.states.PendingScan
import com.guturner.longbox.presentation.pulling.states.PullListScanItem
import com.guturner.longbox.presentation.pulling.states.PullListScanState
import com.guturner.longbox.presentation.pulling.views.QueuedScanOutcome
import com.guturner.longbox.presentation.pulling.views.UpcScanResult
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PullListScanListTest {

    private val week = ComicBookReleaseWeek(CalendarDate(2024, 9, 29), CalendarDate(2024, 10, 5))

    private fun comic(
        id: Long,
        series: String,
    ) = ComicBook(
        id = ComicBookId(id),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(id), series, series, 1, 2016),
        issueNumber = ComicBookIssueNumber("1"),
        title = null,
        coverDate = null,
        storeDate = null,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = emptyList(),
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )

    private val session = PullListScanState(
        week = week,
        items = listOf(
            PullListScanItem(comic(1, "Batman"), upcs = listOf("75960609558200111"), isLoading = false, isScanned = true),
            PullListScanItem(comic(2, "Superman"), upcs = listOf("75960609558200211"), isLoading = false),
            PullListScanItem(comic(3, "Aquaman"), isLoading = true),
            PullListScanItem(comic(4, "Flash"), isLoading = false),
        ),
    )

    @Test
    fun testShowsEachComicsUpcAndProgress() = runComposeUiTest {
        // Given / When
        setContent { PullListScanList(session = session, message = "Checked off!", onDone = {}) }

        // Then
        onNodeWithText("1 of 4 scanned").assertIsDisplayed()
        onNodeWithText("Checked off!").assertIsDisplayed()
        onNodeWithText("75960609558200111").assertIsDisplayed()
        onNodeWithText("75960609558200211").assertIsDisplayed()
        onNodeWithText("Loading UPC…").assertIsDisplayed()
        onNodeWithText("No UPC in the catalog").assertIsDisplayed()
        onNodeWithContentDescription("Batman (2016) #1, scanned").assertIsDisplayed()
        onNodeWithContentDescription("Superman (2016) #1, not scanned").assertIsDisplayed()
    }

    @Test
    fun testDoneLeavesTheScanner() = runComposeUiTest {
        // Given
        var done = 0
        setContent { PullListScanList(session = session, message = null, onDone = { done++ }) }

        // When
        onNodeWithText("Done").performClick()

        // Then
        assertEquals(1, done)
    }

    @Test
    fun testLoadingAndEmptySessions() = runComposeUiTest {
        // Given
        var current: PullListScanState? by mutableStateOf(null)
        setContent { PullListScanList(session = current, message = null, onDone = {}) }

        // Then: before the session starts
        onNodeWithText("Loading your pull list…").assertIsDisplayed()

        // When: nothing left to pick up
        current = PullListScanState(week = week)

        // Then
        onNodeWithText("Everything on this week's pull list is checked off.").assertIsDisplayed()
    }

    @Test
    fun testScanResultMessages() {
        assertEquals("Checked off!", UpcScanResult.CHECKED.message())
        assertEquals("Already scanned", UpcScanResult.ALREADY_SCANNED.message())
        assertEquals("Not on your pull list this week", UpcScanResult.NOT_FOUND.message())
        assertEquals("Got it! It'll be checked off once its UPC loads", UpcScanResult.QUEUED.message())
        assertEquals("Couldn't load your pull list", UpcScanResult.NOT_READY.message())
        assertEquals("Checked off Batman (2016) #1!", QueuedScanOutcome.CheckedOff(comic(1, "Batman")).message())
        assertEquals("A comic you scanned earlier isn't on your pull list this week", QueuedScanOutcome.NotFound.message())
    }

    @Test
    fun testShowsHowManyScansAreWaitingForUpcs() = runComposeUiTest {
        // Given
        var current by mutableStateOf(session.copy(pendingScans = listOf(PendingScan("759606095582", "00311"))))
        setContent { PullListScanList(session = current, message = null, onDone = {}) }

        // Then
        onNodeWithText("1 scan waiting for UPCs to load").assertIsDisplayed()

        // When
        current = session.copy(pendingScans = listOf(PendingScan("759606095582", "00311"), PendingScan("759606095582", "00411")))

        // Then
        onNodeWithText("2 scans waiting for UPCs to load").assertIsDisplayed()
    }

    @Test
    fun testTappingAFailedLookupRetriesIt() = runComposeUiTest {
        // Given: the catalog couldn't be reached for Flash's UPC
        val failed = session.copy(items = listOf(PullListScanItem(comic(4, "Flash"), isLoading = false, lookupFailed = true)))
        val retried = mutableListOf<ComicBookId>()
        setContent { PullListScanList(session = failed, message = null, onDone = {}, onRetryLookup = { retried += it }) }

        // When
        onNodeWithText("Couldn't load UPC. Tap to retry").assertIsDisplayed().performClick()

        // Then
        assertEquals(listOf(ComicBookId(4)), retried)
    }
}
