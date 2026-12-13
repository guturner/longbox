package com.guturner.longbox.ui.collecting

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import com.guturner.longbox.ui.components.LINKED_BY_HAND_DESCRIPTION
import com.guturner.longbox.ui.components.LINKED_BY_HAND_TAG
import kotlin.test.Test
import kotlin.test.assertEquals

/** Where a scan linked by hand shows, and where it starts (FIX-93). */
@OptIn(ExperimentalTestApi::class)
class LinkedByHandTest {

    private val batman = ComicBook(
        id = ComicBookId(1),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(10), "Batman", "Batman", 3, 2016),
        issueNumber = ComicBookIssueNumber("2"),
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

    private val failedScan = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId("e1"),
        scannedBarcode = "75960609558200211",
        state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED,
        comicBook = null,
        ownedCoverName = null,
        addedAtEpochMillis = 0,
    )

    private val calls = mutableListOf<String>()

    @Test
    fun testACoverLinkedByHandCarriesTheBadge() = runComposeUiTest {
        // When
        setContent {
            ComicBookCollectionTile(
                failedScan.copy(state = ComicBookCollectionEntryLifecycleState.IN_STACK, comicBook = batman, isLinkedByHand = true),
                onClick = {},
                onLongClick = {},
            )
        }

        // Then
        onNodeWithTag(LINKED_BY_HAND_TAG, useUnmergedTree = true).assertExists()
        onNodeWithContentDescription(LINKED_BY_HAND_DESCRIPTION, useUnmergedTree = true).assertExists()
    }

    @Test
    fun testACoverMetronMatchedHasNoBadge() = runComposeUiTest {
        // When
        setContent {
            ComicBookCollectionTile(failedScan.copy(state = ComicBookCollectionEntryLifecycleState.IN_STACK, comicBook = batman), onClick = {
            }, onLongClick = {})
        }

        // Then
        onNodeWithTag(LINKED_BY_HAND_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun testAFailedScanOffersLinkingByHand() = runComposeUiTest {
        // Given
        setContent {
            ComicBookDiagnosticsDialog(
                entry = failedScan,
                nowMillis = { 0L },
                onRemove = { calls += "remove" },
                onRescan = null,
                onDismiss = { calls += "dismiss" },
                onLinkByHand = { calls += "link" },
            )
        }

        // When
        onNodeWithText("Link to a Metron issue…").performClick()

        // Then
        assertEquals(listOf("link"), calls)
    }

    @Test
    fun testAScanStillWaitingCantBeLinkedYet() = runComposeUiTest {
        // When
        setContent {
            ComicBookDiagnosticsDialog(
                entry = failedScan.copy(state = ComicBookCollectionEntryLifecycleState.PENDING),
                nowMillis = { 0L },
                onRemove = {},
                onRescan = null,
                onDismiss = {},
                onLinkByHand = { calls += "link" },
            )
        }

        // Then
        onNodeWithText("Link to a Metron issue…").assertDoesNotExist()
    }
}
