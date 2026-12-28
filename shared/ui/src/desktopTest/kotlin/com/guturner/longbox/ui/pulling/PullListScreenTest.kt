package com.guturner.longbox.ui.pulling

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookInCatalogUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.presentation.pulling.views.PullListBuilderViewModel
import com.guturner.longbox.presentation.pulling.views.PullListViewModel
import com.guturner.longbox.testing.FakePullListRepository
import com.guturner.longbox.ui.FakeCatalog
import com.guturner.longbox.ui.FakeCatalogSearch
import com.guturner.longbox.ui.FakeLibrary
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.NOWHERE
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.issue
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals

/** The week's pull list with the real view model. */
@OptIn(ExperimentalTestApi::class)
class PullListScreenTest {

    private val today = CalendarDate(2024, 10, 2)
    private val week = ComicBookReleaseWeek.containing(today).start
    private val batman = issue("Batman", 150)
    private val catalog = FakeCatalog(issues = listOf(batman))
    private val dc = PullListEntry.ByPublisher("DC Comics")
    private val pullList = FakePullListRepository(listOf(dc))
    private val opened = mutableListOf<String>()
    private val browser = object : UriHandler {
        override fun openUri(uri: String) {
            opened += uri
        }
    }

    private fun ComposeUiTest.showPullList(
        isPhone: Boolean = false,
        find: suspend (ComicBook) -> String = { "https://ebay.test/${it.series.name}" },
    ) {
        val viewModel = PullListViewModel(pullList, LookupWeeklyPullListUseCase(catalog) { today }, { today }, LookupComicBookInCatalogUseCase(catalog))
        val builder = PullListBuilderViewModel(FakeCatalogSearch(), pullList, FakeLibrary())
        setContent {
            CompositionLocalProvider(LocalPlatform provides FakePlatform(isCompactLayout = isPhone), LocalUriHandler provides browser) {
                PullListScreen(
                    viewModel,
                    builder,
                    NOWHERE,
                    onScan = null,
                    onOpenComic = { opened += "comic" },
                    marketplaceName = "eBay",
                    findOnMarketplace = find,
                )
            }
        }
    }

    private fun ComposeUiTest.openMenu() = awaitText("#150").performTouchInput { longClick() }

    @Test
    fun testAnIssueIsCheckedOffOrSkippedAndPutBack() = runComposeUiTest {
        // Given
        showPullList(isPhone = true)
        awaitText("#150")

        // When / Then: skipped, then put back from the row
        click("Skip")
        awaitText("Skipped \"Batman (2024) #150\"")
        assertEquals(setOf(batman.id), pullList.skipped(week))
        onAllNodesWithText("Undo")[0].performClick()
        await { pullList.skipped(week).isEmpty() }

        // When / Then
        onNode(isToggleable()).performClick()
        await { pullList.pickedUp(week) == setOf(batman.id) }
        waitUntil { onAllNodesWithText("Skip").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun testExcludingAPublisherCanBeUndone() = runComposeUiTest {
        // Given
        showPullList()

        // When
        openMenu()
        click("Exclude publisher: DC Comics")

        // Then
        awaitText("No longer pulling DC Comics")
        await { dc !in pullList.entries.value }

        // When
        click("Undo")

        // Then
        await { dc in pullList.entries.value }
    }

    @Test
    fun testFindOnEbayOpensTheListingAndSaysWhenItsSlow() = runComposeUiTest {
        // Given: the sellers take their time
        val answer = CompletableDeferred<String>()
        showPullList(find = { answer.await() })

        // When
        openMenu()
        click("Find on eBay")

        // Then
        awaitText("Checking your preferred sellers on eBay…").assertIsDisplayed()

        // When
        answer.complete("https://ebay.test/7")

        // Then
        await { opened == listOf("https://ebay.test/7") }
    }

    @Test
    fun testWithNoSignalItSaysWhatsNeeded() = runComposeUiTest {
        // Given
        catalog.failure = ApplicationError.Offline

        // When
        showPullList()

        // Then
        awaitText("New releases need the home server.", substring = true).assertIsDisplayed()
    }

    @Test
    fun testAQuietWeekIsNotAnEmptyPullList() = runComposeUiTest {
        // Given
        catalog.issues = emptyList()
        showPullList()
        awaitText("No releases this week for your pull list publishers.").assertIsDisplayed()

        // When
        pullList.entries.value = emptyList()

        // Then
        awaitText("Your pull list is empty.", substring = true).assertIsDisplayed()
    }
}
