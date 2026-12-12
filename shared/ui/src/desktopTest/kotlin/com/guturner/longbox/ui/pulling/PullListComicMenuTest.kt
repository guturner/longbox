package com.guturner.longbox.ui.pulling

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PullListComicMenuTest {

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

    /** Every menu callback, in order. */
    private val calls = mutableListOf<String>()

    private fun menu(canExcludeIssue: Boolean = true) = @Composable {
        PullListComicMenu(
            comicBook = batman,
            expanded = true,
            canExcludeIssue = canExcludeIssue,
            onDismiss = { calls += "dismiss" },
            onExcludeIssue = { calls += "issue" },
            onExcludeSeries = { calls += "series" },
            onExcludePublisher = { calls += "publisher" },
        )
    }

    @Test
    fun testFindOnMarketplace() = runComposeUiTest {
        // Given
        setContent {
            PullListComicMenu(
                comicBook = batman,
                expanded = true,
                canExcludeIssue = true,
                onDismiss = { calls += "dismiss" },
                onExcludeIssue = { calls += "issue" },
                onExcludeSeries = { calls += "series" },
                onExcludePublisher = { calls += "publisher" },
                marketplaceName = "eBay",
                onFindOnMarketplace = { calls += "marketplace" },
            )
        }

        // When
        onNodeWithText("Find on eBay").performClick()

        // Then
        assertEquals(listOf("dismiss", "marketplace"), calls)
    }

    @Test
    fun testNoMarketplaceItemWithoutAMarketplace() = runComposeUiTest {
        // Given / When
        setContent(menu())

        // Then
        onNodeWithText("Find on eBay").assertDoesNotExist()
    }

    @Test
    fun testExcludeThisIssue() = runComposeUiTest {
        // Given
        setContent(menu())

        // When
        onNodeWithText("Exclude this issue").performClick()

        // Then
        assertEquals(listOf("dismiss", "issue"), calls)
    }

    @Test
    fun testExcludeItsSeries() = runComposeUiTest {
        // Given
        setContent(menu())

        // When
        onNodeWithText("Exclude series: Batman (2016)").performClick()

        // Then
        assertEquals(listOf("dismiss", "series"), calls)
    }

    @Test
    fun testExcludeItsPublisher() = runComposeUiTest {
        // Given
        setContent(menu())

        // When
        onNodeWithText("Exclude publisher: DC Comics").performClick()

        // Then
        assertEquals(listOf("dismiss", "publisher"), calls)
    }

    @Test
    fun testIssueOptionIsHiddenOncePickedUpOrSkipped() = runComposeUiTest {
        // When
        setContent(menu(canExcludeIssue = false))

        // Then
        onNodeWithText("Exclude this issue").assertDoesNotExist()
    }
}
