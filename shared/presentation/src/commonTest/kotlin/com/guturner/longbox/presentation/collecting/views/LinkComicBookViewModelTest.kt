package com.guturner.longbox.presentation.collecting.views

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.usecases.LinkComicBookUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.MockComicBookCatalogSearchRepository
import com.guturner.longbox.presentation.MockComicBookCollectionLinkRepository
import com.guturner.longbox.presentation.collecting.states.LinkComicBookStep
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LinkComicBookViewModelTest {

    private val batman = ComicBookSeriesSummary(ComicBookSeriesId(500), "Batman (2016)", Fixtures.dcComicBookPublisher, yearBegan = 2016)
    private val issue = Fixtures.comicBook(42, Fixtures.dcComicBookPublisher)

    private val search = MockComicBookCatalogSearchRepository().apply {
        series += batman
        issues[batman.id to "2"] = listOf(issue)
    }
    private val links = MockComicBookCollectionLinkRepository()

    /** A failed scan of issue #2: its add-on, 00211, says so. */
    private val entry = Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), scannedBarcode = "75960609558200211")

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = LinkComicBookViewModel(entry, search, LinkComicBookUseCase(links), searchDebounceMillis = 0)

    @Test
    fun testStartsOnTheSeriesStepWithTheBarcodesIssueNumber() = runTest {
        // When
        val vm = viewModel()

        // Then
        val state = vm.state.value
        assertEquals(LinkComicBookStep.SERIES, state.step)
        assertEquals("75960609558200211", state.scannedBarcode)
        assertEquals("2", state.issueNumber)
    }

    @Test
    fun testNewsstandCodeListsTheIssuesTheCatalogHasUnderIt() = runTest {
        // Given: a February Conan the Barbarian Metron lists on four years' Februaries (FIX-101)
        val februaries = listOf(Fixtures.comicBook(71, Fixtures.dcComicBookPublisher), Fixtures.comicBook(83, Fixtures.dcComicBookPublisher))
        search.issuesByBarcode["07148602498902"] = februaries
        val newsstand = Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e2"), scannedBarcode = "07148602498902")

        // When
        val vm = LinkComicBookViewModel(newsstand, search, LinkComicBookUseCase(links), searchDebounceMillis = 0)

        // Then: listed straight away, with no issue number to guess from the month
        val state = vm.state.value
        assertTrue(state.isPeriodical)
        assertEquals(Loadable.Ready(februaries), state.barcodeMatches)
        assertEquals("", state.issueNumber)
        assertEquals(listOf("07148602498902"), search.barcodeQueries)

        // When: one is picked
        vm.link(februaries[1])

        // Then
        assertTrue(vm.state.value.isLinked)
    }

    @Test
    fun testNewsstandMatchesThatFailCanBeAskedForAgain() = runTest {
        // Given
        search.searchError = ApplicationError.Offline
        val newsstand = Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e2"), scannedBarcode = "07148602498902")
        val vm = LinkComicBookViewModel(newsstand, search, LinkComicBookUseCase(links), searchDebounceMillis = 0)
        assertIs<Loadable.Failed>(vm.state.value.barcodeMatches)

        // When
        search.searchError = null
        vm.loadBarcodeMatches()

        // Then
        assertEquals(Loadable.Ready(emptyList()), vm.state.value.barcodeMatches)
    }

    @Test
    fun testFiveDigitCodeIsNotListedByBarcode() = runTest {
        // When
        val state = viewModel().state.value

        // Then: it names one issue, so the series search is the way
        assertFalse(state.isPeriodical)
        assertNull(state.barcodeMatches)
        assertTrue(search.barcodeQueries.isEmpty())
    }

    @Test
    fun testWithoutAnAddOnTheIssueNumberStartsBlank() = runTest {
        // When
        val vm = LinkComicBookViewModel(entry.copy(scannedBarcode = "759606095582"), search, LinkComicBookUseCase(links), searchDebounceMillis = 0)

        // Then
        assertEquals("", vm.state.value.issueNumber)
    }

    @Test
    fun testSearchesSeriesOnceTheQueryIsLongEnough() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.updateSeriesQuery("b")
        val tooShort = vm.state.value.seriesResults
        vm.updateSeriesQuery(" bat ")

        // Then
        assertEquals(Loadable.Ready(emptyList()), tooShort)
        assertEquals(Loadable.Ready(listOf(batman)), vm.state.value.seriesResults)
        assertEquals(listOf("bat"), search.seriesQueries.map { it.first })
        assertEquals(" bat ", vm.state.value.seriesQuery)
    }

    @Test
    fun testPickingASeriesFindsTheIssueStraightAway() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.selectSeries(batman)

        // Then
        val state = vm.state.value
        assertEquals(LinkComicBookStep.ISSUE, state.step)
        assertEquals(batman, state.selectedSeries)
        assertEquals(Loadable.Ready(listOf(issue)), state.issues)
        assertEquals(listOf(batman.id to "2"), search.issueQueries)
    }

    @Test
    fun testAnotherIssueNumberCanBeLookedUp() = runTest {
        // Given
        val vm = viewModel()
        vm.selectSeries(batman)

        // When
        vm.updateIssueNumber(" 3 ")
        val cleared = vm.state.value.issues
        vm.findIssues()

        // Then
        assertNull(cleared, "results for the old number go")
        assertEquals(Loadable.Ready(emptyList<ComicBook>()), vm.state.value.issues)
        assertEquals(batman.id to "3", search.issueQueries.last())
    }

    @Test
    fun testFindIssuesNeedsASeriesAndANumber() = runTest {
        // Given
        val vm = LinkComicBookViewModel(entry.copy(scannedBarcode = "759606095582"), search, LinkComicBookUseCase(links), searchDebounceMillis = 0)

        // When
        vm.findIssues()
        vm.selectSeries(batman)
        vm.findIssues()

        // Then
        assertTrue(search.issueQueries.isEmpty())
        assertNull(vm.state.value.issues)
    }

    @Test
    fun testAFailedIssueSearchIsShown() = runTest {
        // Given
        search.searchError = ApplicationError.Offline
        val vm = viewModel()

        // When
        vm.selectSeries(batman)

        // Then
        assertIs<Loadable.Failed>(vm.state.value.issues)
    }

    @Test
    fun testBackReturnsToTheSeriesSearch() = runTest {
        // Given
        val vm = viewModel()
        vm.updateSeriesQuery("bat")
        vm.selectSeries(batman)

        // When
        vm.back()

        // Then
        val state = vm.state.value
        assertEquals(LinkComicBookStep.SERIES, state.step)
        assertNull(state.selectedSeries)
        assertNull(state.issues)
        assertEquals("bat", state.seriesQuery)
    }

    @Test
    fun testLinkingTheIssueFinishes() = runTest {
        // Given
        val vm = viewModel()
        vm.selectSeries(batman)

        // When
        vm.link(issue)

        // Then
        assertEquals(listOf(entry.id to issue.id), links.linked)
        assertTrue(vm.state.value.isLinked)
        assertFalse(vm.state.value.isLinking)
    }

    @Test
    fun testLinkingTwiceAtOnceSendsOneLink() = runTest {
        // Given
        val gate = CompletableDeferred<Unit>()
        links.gate = gate
        val vm = viewModel()

        // When
        vm.link(issue)
        val linking = vm.state.value.isLinking
        vm.link(issue)
        gate.complete(Unit)

        // Then
        assertTrue(linking)
        assertEquals(1, links.linked.size)
    }

    @Test
    fun testAFailedLinkIsShownAndCanBeTriedAgain() = runTest {
        // Given
        links.error = ApplicationError.Offline
        val vm = viewModel()

        // When
        vm.link(issue)

        // Then
        val state = vm.state.value
        assertEquals(ApplicationError.Offline.toUiMessage(), state.error)
        assertFalse(state.isLinked)
        assertFalse(state.isLinking)
    }
}
