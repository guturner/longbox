package com.guturner.longbox.presentation.pulling.views

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.MockComicBookCatalogSearchRepository
import com.guturner.longbox.presentation.MockComicBookCollectionRepository
import com.guturner.longbox.presentation.MockPullListRepository
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import com.guturner.longbox.presentation.pulling.states.PullListBuilderStep
import com.guturner.longbox.presentation.pulling.states.PullListEntryKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PullListBuilderViewModelTest {

    private val image = ComicBookPublisher(PublisherId(7), "Image")
    private val marvel = ComicBookPublisher(PublisherId(8), "Marvel")
    private val saga = ComicBookSeriesSummary(ComicBookSeriesId(500), "Saga (2012)", image, yearBegan = 2012)
    private val savageDragon = ComicBookSeriesSummary(ComicBookSeriesId(501), "Savage Dragon (1993)", image, yearBegan = 1993)
    private val savageAvengers = ComicBookSeriesSummary(ComicBookSeriesId(600), "Savage Avengers (2019)", marvel, yearBegan = 2019)

    private val search = MockComicBookCatalogSearchRepository().apply {
        publishers += listOf(image, marvel)
        series += listOf(saga, savageDragon, savageAvengers)
    }
    private val pullListRepository = MockPullListRepository()
    private val collectionRepository = MockComicBookCollectionRepository()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = PullListBuilderViewModel(search, pullListRepository, collectionRepository)

    /** Lets a pending search's pause in typing run out. */
    private fun TestScope.finishTyping() {
        advanceTimeBy(PullListBuilderViewModel.SEARCH_DEBOUNCE_MILLIS + 1)
        runCurrent()
    }

    @Test
    fun testStartsAtStepOneLookingForAPublisher() = runTest {
        // When
        val state = viewModel().state.value

        // Then
        assertEquals(PullListBuilderStep.CHOOSE, state.step)
        assertEquals(PullListEntryKind.PUBLISHER, state.kind)
        assertNull(state.draft)
    }

    @Test
    fun testSuggestionsComeFromTheCollection() = runTest {
        // Given: two copies of one DC book, an Image book, a release-listing placeholder publisher and an unresolved scan
        val dcComic = Fixtures.comicBook(1, Fixtures.dcComicBookPublisher)
        val imageComic = Fixtures.comicBook(2, Fixtures.imageComicsComicBookPublisher)
        val placeholderComic = Fixtures.comicBook(3, ComicBookPublisher(PublisherId(0), "Titan Comics"))
        collectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), imageComic),
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e2"), dcComic),
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e3"), dcComic),
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e4"), placeholderComic),
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e5"), state = ComicBookCollectionEntryLifecycleState.PENDING),
        )

        // When
        val state = viewModel().state.value

        // Then: each once, alphabetical, and only publishers with a real catalog id
        assertEquals(listOf(Fixtures.dcComicBookPublisher, Fixtures.imageComicsComicBookPublisher), state.suggestedPublishers)
        assertEquals(listOf("Series 1 (2024)", "Series 2 (2024)", "Series 3 (2024)"), state.suggestedSeries.map { it.displayName })
        assertEquals(Fixtures.imageComicsComicBookPublisher, state.suggestedSeries[1].publisher)
    }

    @Test
    fun testSuggestionsFollowTheCollection() = runTest {
        // Given
        val vm = viewModel()

        // When: a scan resolves in the background
        collectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), Fixtures.comicBook(2, Fixtures.imageComicsComicBookPublisher)),
        )

        // Then
        assertEquals(listOf(Fixtures.imageComicsComicBookPublisher), vm.state.value.suggestedPublishers)
    }

    @Test
    fun testPublisherSearchWaitsForAPauseInTyping() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.updateQuery("im")
        vm.updateQuery("ima")
        advanceTimeBy(PullListBuilderViewModel.SEARCH_DEBOUNCE_MILLIS - 1)
        runCurrent()

        // Then: nothing sent mid-word
        assertTrue(search.publisherQueries.isEmpty())
        assertEquals("ima", vm.state.value.query)

        // When
        finishTyping()

        // Then: only the last query goes out
        assertEquals(listOf("ima"), search.publisherQueries)
        assertEquals(Loadable.Ready(listOf(image)), vm.state.value.publisherResults)
    }

    @Test
    fun testQueriesShorterThanTwoCharactersAreNotSearched() = runTest {
        // Given
        val vm = viewModel()
        vm.updateQuery("image")
        finishTyping()

        // When
        vm.updateQuery(" i ")
        finishTyping()

        // Then: the old results clear without a request
        assertEquals(listOf("image"), search.publisherQueries)
        assertEquals(Loadable.Ready(emptyList<ComicBookPublisher>()), vm.state.value.publisherResults)
    }

    @Test
    fun testSwitchingToTitleSearchesSeriesWithTheSameText() = runTest {
        // Given
        val vm = viewModel()
        vm.updateQuery("savage")
        finishTyping()

        // When
        vm.chooseKind(PullListEntryKind.TITLE)
        finishTyping()

        // Then: across every publisher
        assertEquals(PullListEntryKind.TITLE, vm.state.value.kind)
        assertEquals(listOf<Pair<String, PublisherId?>>("savage" to null), search.seriesQueries)
        assertEquals(Loadable.Ready(listOf(savageDragon, savageAvengers)), vm.state.value.seriesResults)
    }

    @Test
    fun testChoosingTheCurrentKindDoesNotSearchAgain() = runTest {
        // Given
        val vm = viewModel()
        vm.updateQuery("image")
        finishTyping()

        // When
        vm.chooseKind(PullListEntryKind.PUBLISHER)
        finishTyping()

        // Then
        assertEquals(listOf("image"), search.publisherQueries)
    }

    @Test
    fun testSearchFailureIsShown() = runTest {
        // Given
        search.searchError = ApplicationError.Offline
        val vm = viewModel()
        vm.chooseKind(PullListEntryKind.TITLE)

        // When
        vm.updateQuery("saga")
        finishTyping()

        // Then
        assertEquals(Loadable.Failed(ApplicationError.Offline.toUiMessage()), vm.state.value.seriesResults)
    }

    @Test
    fun testChoosingATitleMovesToTheIssueRange() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.selectSeries(saga)

        // Then: with no range, the whole series
        val state = vm.state.value
        assertEquals(PullListBuilderStep.ISSUE_RANGE, state.step)
        assertEquals(saga, state.selectedSeries)
        assertEquals(PullListEntry.BySeries(ComicBookSeriesId(500), "Saga (2012)", "Image"), state.draft)
    }

    @Test
    fun testSavingATitleWithARangeAddsIt() = runTest {
        // Given
        val vm = viewModel()
        vm.selectSeries(saga)

        // When
        vm.updateFromIssue(" #55 ")
        vm.updateToIssue("66")
        val saved = vm.save()

        // Then
        assertTrue(saved)
        assertEquals(
            listOf(PullListEntry.BySeries(ComicBookSeriesId(500), "Saga (2012)", "Image", fromIssue = "55", toIssue = "66")),
            pullListRepository.entries.value,
        )
    }

    @Test
    fun testAnOpenEndedRangeHasNoEnd() = runTest {
        // Given
        val vm = viewModel()
        vm.selectSeries(saga)

        // When
        vm.updateFromIssue("55")
        vm.updateToIssue("  ")

        // Then
        assertEquals(PullListEntry.BySeries(ComicBookSeriesId(500), "Saga (2012)", "Image", fromIssue = "55"), vm.state.value.draft)
    }

    @Test
    fun testABackwardsRangeCannotBeSaved() = runTest {
        // Given
        val vm = viewModel()
        vm.selectSeries(saga)

        // When
        vm.updateFromIssue("66")
        vm.updateToIssue("55")
        val saved = vm.save()

        // Then
        assertFalse(vm.state.value.isRangeValid)
        assertNull(vm.state.value.draft)
        assertFalse(saved)
        assertTrue(pullListRepository.entries.value.isEmpty())
    }

    @Test
    fun testChoosingAPublisherListsItsTitlesStraightAway() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.selectPublisher(image)
        runCurrent()

        // Then: no pause needed for the first, unfiltered page
        val state = vm.state.value
        assertEquals(PullListBuilderStep.EXCLUSIONS, state.step)
        assertEquals(image, state.selectedPublisher)
        assertEquals(listOf<Pair<String, PublisherId?>>("" to PublisherId(7)), search.seriesQueries)
        assertEquals(Loadable.Ready(listOf(saga, savageDragon)), state.exclusionResults)
        assertEquals(PullListEntry.ByPublisher("Image"), state.draft)
    }

    @Test
    fun testFilteringAPublishersTitlesWaitsForAPause() = runTest {
        // Given
        val vm = viewModel()
        vm.selectPublisher(image)
        runCurrent()

        // When
        vm.updateExclusionQuery("sav")
        runCurrent()

        // Then
        assertEquals(1, search.seriesQueries.size)

        // When
        finishTyping()

        // Then
        assertEquals<Pair<String, PublisherId?>>("sav" to PublisherId(7), search.seriesQueries.last())
        assertEquals(Loadable.Ready(listOf(savageDragon)), vm.state.value.exclusionResults)
        assertEquals("sav", vm.state.value.exclusionQuery)
    }

    @Test
    fun testExclusionSearchFailureIsShown() = runTest {
        // Given
        search.searchError = ApplicationError.Offline
        val vm = viewModel()

        // When
        vm.selectPublisher(image)
        runCurrent()

        // Then
        assertEquals(Loadable.Failed(ApplicationError.Offline.toUiMessage()), vm.state.value.exclusionResults)
    }

    @Test
    fun testFilteringTitlesWithoutAPublisherIsIgnored() = runTest {
        // Given
        val vm = viewModel()

        // When
        vm.updateExclusionQuery("saga")
        finishTyping()

        // Then
        assertEquals("", vm.state.value.exclusionQuery)
        assertTrue(search.seriesQueries.isEmpty())
    }

    @Test
    fun testSavingAPublisherWithExclusionsAddsIt() = runTest {
        // Given
        val vm = viewModel()
        vm.selectPublisher(image)

        // When: Savage Dragon is toggled on and off again, Saga stays excluded
        vm.toggleExclusion(saga)
        vm.toggleExclusion(savageDragon)
        vm.toggleExclusion(savageDragon)
        val saved = vm.save()

        // Then
        assertTrue(saved)
        assertEquals(
            listOf(PullListEntry.ByPublisher("Image", listOf(SeriesExclusion(ComicBookSeriesId(500), "Saga (2012)")))),
            pullListRepository.entries.value,
        )
    }

    @Test
    fun testSavingAPublisherReplacesTheEntryAlreadyFollowingIt() = runTest {
        // Given: all of Image followed already, plus one Marvel title
        val marvelTitle = PullListEntry.BySeries(ComicBookSeriesId(600), "Savage Avengers (2019)", "Marvel")
        pullListRepository.entries.value = listOf(PullListEntry.ByPublisher("Image"), marvelTitle)
        val vm = viewModel()
        vm.selectPublisher(image)

        // When
        vm.toggleExclusion(saga)
        vm.save()

        // Then: one Image entry, so Saga really is left out
        assertEquals(
            listOf(marvelTitle, PullListEntry.ByPublisher("Image", listOf(SeriesExclusion(ComicBookSeriesId(500), "Saga (2012)")))),
            pullListRepository.entries.value,
        )
    }

    @Test
    fun testChoosingAnotherPublisherClearsExclusions() = runTest {
        // Given
        val vm = viewModel()
        vm.selectPublisher(image)
        vm.toggleExclusion(saga)
        vm.back()

        // When
        vm.selectPublisher(marvel)

        // Then
        assertTrue(vm.state.value.excludedSeries.isEmpty())
        assertEquals(PullListEntry.ByPublisher("Marvel"), vm.state.value.draft)
    }

    @Test
    fun testBackReturnsToStepOneKeepingTheSearch() = runTest {
        // Given
        val vm = viewModel()
        vm.chooseKind(PullListEntryKind.TITLE)
        vm.updateQuery("saga")
        finishTyping()
        vm.selectSeries(saga)

        // When
        vm.back()

        // Then
        val state = vm.state.value
        assertEquals(PullListBuilderStep.CHOOSE, state.step)
        assertEquals("saga", state.query)
        assertEquals(Loadable.Ready(listOf(saga)), state.seriesResults)
        assertNull(state.selectedSeries)
        assertNull(state.draft)
        assertFalse(vm.save())
    }

    @Test
    fun testStartOpensAFreshBuilderKeepingSuggestions() = runTest {
        // Given
        collectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(ComicBookCollectionEntryId("e1"), Fixtures.comicBook(1, Fixtures.dcComicBookPublisher)),
        )
        val vm = viewModel()
        vm.chooseKind(PullListEntryKind.TITLE)
        vm.updateQuery("saga")
        finishTyping()
        vm.selectSeries(saga)
        vm.updateFromIssue("10")

        // When
        vm.start()
        finishTyping()

        // Then
        val state = vm.state.value
        assertEquals(PullListBuilderStep.CHOOSE, state.step)
        assertEquals(PullListEntryKind.PUBLISHER, state.kind)
        assertEquals("", state.query)
        assertEquals("", state.fromIssue)
        assertEquals(Loadable.Ready(emptyList<ComicBookSeriesSummary>()), state.seriesResults)
        assertEquals(listOf(Fixtures.dcComicBookPublisher), state.suggestedPublishers)
    }
}
