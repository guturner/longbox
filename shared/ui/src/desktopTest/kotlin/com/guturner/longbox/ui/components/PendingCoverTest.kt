package com.guturner.longbox.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class PendingCoverTest {

    private val batman = ComicBook(
        id = ComicBookId(1),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(10), "Batman", "Batman", 3, 2016),
        issueNumber = ComicBookIssueNumber("150"),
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

    private fun entry(
        state: ComicBookCollectionEntryLifecycleState,
        comicBook: ComicBook? = null,
        isQueuedOnDevice: Boolean = false,
    ) = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId("e1"),
        scannedBarcode = "75960609558200111",
        state = state,
        comicBook = comicBook,
        ownedCoverName = null,
        addedAtEpochMillis = 0,
        isQueuedOnDevice = isQueuedOnDevice,
    )

    @Test
    fun testStatusOfEachKindOfScan() {
        assertEquals(PendingScanStatus.SAVED_OFFLINE, PendingScanStatus.of(entry(ComicBookCollectionEntryLifecycleState.PENDING, isQueuedOnDevice = true)))
        assertEquals(PendingScanStatus.PROCESSING, PendingScanStatus.of(entry(ComicBookCollectionEntryLifecycleState.PENDING)))
        assertEquals(PendingScanStatus.NOT_FOUND, PendingScanStatus.of(entry(ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)))
        // Queued on the device wins: the server hasn't even seen it yet
        assertEquals(
            PendingScanStatus.SAVED_OFFLINE,
            PendingScanStatus.of(entry(ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED, isQueuedOnDevice = true)),
        )
        // Resolved: a real cover, no status
        assertNull(PendingScanStatus.of(entry(ComicBookCollectionEntryLifecycleState.IN_BOX, comicBook = batman)))
    }

    @Test
    fun testEachStatusHasItsOwnIcon() {
        assertEquals(Icons.Filled.CloudUpload, PendingScanStatus.SAVED_OFFLINE.icon)
        assertEquals(Icons.Filled.HourglassTop, PendingScanStatus.PROCESSING.icon)
        assertEquals(Icons.Filled.SearchOff, PendingScanStatus.NOT_FOUND.icon)
        assertEquals(PendingScanStatus.entries.size, PendingScanStatus.entries.map { it.icon }.toSet().size)
    }

    @Test
    fun testShowsStatusIconAndLabelWithDetail() = runComposeUiTest {
        // Given / When
        setContent { PendingCover(PendingScanStatus.SAVED_OFFLINE, detail = "75960609558200111") }

        // Then
        onNodeWithTag(pendingStatusTag(PendingScanStatus.SAVED_OFFLINE)).assertIsDisplayed()
        onNodeWithText("Saved offline\n75960609558200111").assertIsDisplayed()
    }

    @Test
    fun testProcessingAndNotFoundShowTheirOwnStatus() = runComposeUiTest {
        // Given / When: no detail line
        setContent {
            Row {
                PendingCover(PendingScanStatus.PROCESSING, modifier = Modifier.weight(1f))
                PendingCover(PendingScanStatus.NOT_FOUND, colorKey = 3, modifier = Modifier.weight(1f))
            }
        }

        // Then
        onNodeWithTag(pendingStatusTag(PendingScanStatus.PROCESSING)).assertIsDisplayed()
        onNodeWithText("Still Processing").assertIsDisplayed()
        onNodeWithTag(pendingStatusTag(PendingScanStatus.NOT_FOUND)).assertIsDisplayed()
        onNodeWithText("Not in catalog").assertIsDisplayed()
    }
}
