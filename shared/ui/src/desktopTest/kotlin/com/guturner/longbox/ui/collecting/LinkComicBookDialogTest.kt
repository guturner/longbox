package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.collecting.usecases.LinkComicBookUseCase
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.presentation.collecting.states.LinkComicBookState
import com.guturner.longbox.presentation.collecting.states.LinkComicBookStep
import com.guturner.longbox.presentation.collecting.views.LinkComicBookViewModel
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.ui.collecting.LinkComicBookDialog
import com.guturner.longbox.ui.components.ISSUE_CANDIDATE_TAG
import kotlin.test.Test
import kotlin.test.assertEquals

/** Linking a scan Metron couldn't match by hand (FIX-93). */
@OptIn(ExperimentalTestApi::class)
class LinkComicBookDialogTest {

    private val dc = ComicBookPublisher(PublisherId(2), "DC Comics")
    private val batman = ComicBookSeriesSummary(ComicBookSeriesId(500), "Batman (2016)", dc, yearBegan = 2016)
    private val issue = ComicBook(
        id = ComicBookId(42),
        publisher = dc,
        series = ComicBookSeries(ComicBookSeriesId(500), "Batman", "Batman", 3, 2016),
        issueNumber = ComicBookIssueNumber("2"),
        title = null,
        coverDate = null,
        storeDate = null,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = emptyList(),
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = "75960609558200111",
    )

    private val calls = mutableListOf<String>()

    private val seriesStep = LinkComicBookState(scannedBarcode = "75960609558200211", issueNumber = "2")
    private val issueStep = seriesStep.copy(step = LinkComicBookStep.ISSUE, selectedSeries = batman, issues = Loadable.Ready(listOf(issue)))

    private fun ComposeUiTest.show(state: LinkComicBookState) = setContent {
        LinkComicBookDialog(
            state = state,
            onSeriesQueryChange = { calls += "query $it" },
            onSelectSeries = { calls += "series ${it.id.value}" },
            onIssueNumberChange = { calls += "number $it" },
            onFindIssues = { calls += "find" },
            onLink = { calls += "link ${it.id.value}" },
            onBack = { calls += "back" },
            onDismiss = { calls += "dismiss" },
        )
    }

    @Test
    fun testSaysTheCopyKeepsItsBarcodeAndIsMarked() = runComposeUiTest {
        // When
        show(seriesStep)

        // Then
        onNodeWithText("Link to a Metron issue").assertExists()
        onNodeWithText("75960609558200211", substring = true).assertExists()
        onNodeWithText("marked as linked by hand", substring = true).assertExists()
        onNodeWithText("Type at least 2 letters", substring = true).assertExists()
    }

    @Test
    fun testNewsstandCodeListsItsIssuesByCoverDate() = runComposeUiTest {
        // Given: a February Conan; Metron lists the code on #71, Feb 1977 (FIX-101)
        val conan71 = issue.copy(id = ComicBookId(71), issueNumber = ComicBookIssueNumber("71"), coverDate = CalendarDate(1977, 2, 1), upc = "0714860249802")
        show(LinkComicBookState(scannedBarcode = "07148602498902", isPeriodical = true, barcodeMatches = Loadable.Ready(listOf(conan71))))

        // Then: why the year is unknown, and the issue with its cover date
        onNodeWithText("on a newsstand comic the small code is only the month", substring = true).assertExists()
        onNodeWithText("later scans of it go to the same issue", substring = true).assertDoesNotExist()
        onNodeWithText("Cover date Feb 1977").assertExists()

        // When
        onNodeWithText("Batman (2016) #71").performClick()

        // Then
        assertEquals(listOf("link 71"), calls)
    }

    @Test
    fun testNewsstandCodeWithNothingListedPointsToTheSearch() = runComposeUiTest {
        // When
        show(LinkComicBookState(scannedBarcode = "07148602498902", isPeriodical = true, barcodeMatches = Loadable.Ready(emptyList())))

        // Then
        onNodeWithText("Metron lists no issues with this barcode. Search for the title instead.").assertExists()
    }

    @Test
    fun testNewsstandLookupFailureCanBeRetried() = runComposeUiTest {
        // Given
        var retries = 0
        setContent {
            LinkComicBookDialog(
                state = LinkComicBookState(scannedBarcode = "07148602498902", isPeriodical = true, barcodeMatches = Loadable.Failed(UiMessage("Offline"))),
                onSeriesQueryChange = {},
                onSelectSeries = {},
                onIssueNumberChange = {},
                onFindIssues = {},
                onLink = {},
                onBack = {},
                onDismiss = {},
                onRetryBarcodeMatches = { retries++ },
            )
        }

        // When
        onNodeWithText("Retry").performClick()

        // Then
        assertEquals(1, retries)
    }

    @Test
    fun testSearchingAndPickingASeries() = runComposeUiTest {
        // Given
        show(seriesStep.copy(seriesQuery = "bat", seriesResults = Loadable.Ready(listOf(batman))))

        // When
        onNodeWithText("Batman (2016)").performClick()
        onNodeWithText("Cancel").performClick()

        // Then
        assertEquals(listOf("series 500", "dismiss"), calls)
    }

    @Test
    fun testNoSeriesMatch() = runComposeUiTest {
        // When
        show(seriesStep.copy(seriesQuery = "zzz"))

        // Then
        onNodeWithText("No titles match.").assertExists()
    }

    @Test
    fun testPickingTheIssueByItsCover() = runComposeUiTest {
        // Given
        show(issueStep)

        // When
        onNodeWithTag(ISSUE_CANDIDATE_TAG).performClick()
        onNodeWithText("Find").performClick()
        onNodeWithText("Back").performClick()

        // Then: Metron's own barcode is shown beside it, so the typo can be spotted
        onNodeWithText("Metron's barcode: 75960609558200111").assertExists()
        assertEquals(listOf("link 42", "find", "back"), calls)
    }

    @Test
    fun testTypingAnotherIssueNumber() = runComposeUiTest {
        // Given
        show(issueStep.copy(issueNumber = "", issues = null))

        // When
        onNodeWithText("Issue #").performTextInput("3")

        // Then
        onNodeWithText("Enter the issue number, then Find.").assertExists()
        assertEquals(listOf("number 3"), calls)
    }

    @Test
    fun testNoSuchIssueAndErrors() = runComposeUiTest {
        // When
        show(issueStep.copy(issues = Loadable.Ready(emptyList()), error = UiMessage("Couldn't reach Longbox")))

        // Then
        onNodeWithText("Metron has no #2 in this series.").assertExists()
        onNodeWithText("Couldn't reach Longbox").assertExists()
    }

    @Test
    fun testLinkingThroughTheViewModelClosesTheDialog() = runComposeUiTest {
        // Given: the scan's add-on says #2, so picking the series finds it straight away
        val linked = mutableListOf<ComicBookId>()
        val search = object : ComicBookCatalogSearchRepository {
            override suspend fun searchPublishers(query: String): Result<List<ComicBookPublisher>> = Result.Success(emptyList())
            override suspend fun searchSeries(
                query: String,
                publisherId: PublisherId?,
            ): Result<List<ComicBookSeriesSummary>> = Result.Success(listOf(batman))
            override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> = Result.Success(emptyList())
            override suspend fun searchIssues(
                seriesId: ComicBookSeriesId,
                issueNumber: String,
            ): Result<List<ComicBook>> = Result.Success(listOf(issue))
            override suspend fun searchIssuesByBarcode(barcode: String): Result<List<ComicBook>> = Result.Success(emptyList())
        }
        val links = object : ComicBookCollectionLinkRepository {
            override suspend fun linkComicBookCollectionEntry(
                entryId: ComicBookCollectionEntryId,
                comicBookId: ComicBookId,
            ): Result<Unit> {
                linked += comicBookId
                return Result.Success(Unit)
            }
            override suspend fun unlinkComicBookCollectionEntry(entryId: ComicBookCollectionEntryId): Result<Unit> = Result.Success(Unit)
        }
        val entry = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId("e1"),
            scannedBarcode = "75960609558200211",
            state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED,
            comicBook = null,
            ownedCoverName = null,
            addedAtEpochMillis = 0,
        )
        val viewModel = LinkComicBookViewModel(entry, search, LinkComicBookUseCase(links), searchDebounceMillis = 0)
        setContent { LinkComicBookDialog(viewModel, onDismiss = { calls += "dismiss" }) }

        // When
        onNodeWithText("Search titles…").performTextInput("bat")
        waitUntil { onAllNodesWithText("Batman (2016)").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Batman (2016)").performClick()
        waitUntil { onAllNodesWithTag(ISSUE_CANDIDATE_TAG).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag(ISSUE_CANDIDATE_TAG).performClick()
        waitUntil { calls.isNotEmpty() }

        // Then
        assertEquals(listOf(ComicBookId(42)), linked)
        assertEquals(listOf("dismiss"), calls)
    }

    @Test
    fun testEachWaitSaysWhatItsFor() = runComposeUiTest {
        // Given
        var state by mutableStateOf(seriesStep.copy(seriesQuery = "batman", seriesResults = Loadable.Loading))
        setContent { LinkComicBookDialog(state, {}, {}, {}, {}, {}, {}, {}) }

        // Then
        onNodeWithText("Searching…").assertExists()

        // When / Then
        state = LinkComicBookState(scannedBarcode = "07148602498902", isPeriodical = true, barcodeMatches = Loadable.Loading)
        onNodeWithText("Looking up issues with this barcode…").assertExists()

        // When / Then
        state = issueStep.copy(issues = Loadable.Loading)
        onNodeWithText("Looking it up…").assertExists()

        // When / Then
        state = issueStep.copy(isLinking = true)
        onNodeWithText("Linking…").assertExists()
    }
}
