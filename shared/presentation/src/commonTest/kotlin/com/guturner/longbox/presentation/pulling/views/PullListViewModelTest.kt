package com.guturner.longbox.presentation.pulling.views

import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.SeriesExclusion
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.MockComicBookCatalogRepository
import com.guturner.longbox.presentation.MockPullListRepository
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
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
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PullListViewModelTest {

    private val dcComic = Fixtures.comicBook(1, Fixtures.dcComicBookPublisher)
    private val imageComic = Fixtures.comicBook(2, Fixtures.imageComicsComicBookPublisher)
    private val dynamiteComic = Fixtures.comicBook(3, Fixtures.dynamiteEntertainmentComicBookPublisher)

    private val dcOnPullList = PullListEntry.ByPublisher("DC Comics")
    private val imageSeriesOnPullList = PullListEntry.BySeries(imageComic.series.id, "Series 2", "Image Comics")

    private val clock = Clock { CalendarDate(2024, 10, 2) } // a Wednesday: new comic book day

    private val pullListRepository = MockPullListRepository()
    private val catalogRepository = MockComicBookCatalogRepository()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * Builds the view model with [comics] released every week, and subscribes to [PullListViewModel.state]
     * the way the screen does — it's WhileSubscribed, so without a collector it never leaves its initial value.
     */
    private fun TestScope.viewModel(comics: List<ComicBook>): PullListViewModel {
        catalogRepository.comicBooks = comics
        val useCase = LookupWeeklyPullListUseCase(catalogRepository, clock)
        val vm = PullListViewModel(pullListRepository, useCase, clock)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    private fun PullListViewModel.readyComicBooks(): List<ComicBook> = assertIs<Loadable.Ready<List<ComicBook>>>(state.value.comicBooks).value

    @Test
    fun testInitLoadsWeekContainingToday() = runTest {
        // Given / When
        val vm = viewModel(listOf(dcComic))

        // Then: the Sunday-to-Saturday week around today's Wednesday, fetched exactly once
        assertEquals(THIS_WEEK, vm.state.value.week)
        assertEquals(listOf(THIS_WEEK), catalogRepository.requestedWeeks)
    }

    @Test
    fun testShowsOnlyComicsMatchingPullList() = runTest {
        // Given: following DC as a publisher and one Image series
        pullListRepository.entries.value = listOf(dcOnPullList, imageSeriesOnPullList)

        // When
        val vm = viewModel(listOf(dcComic, imageComic, dynamiteComic))

        // Then: Dynamite isn't followed, so it's hidden
        assertEquals(setOf(dcComic, imageComic), vm.readyComicBooks().toSet())
        assertTrue(vm.state.value.hasComicBooks)
    }

    @Test
    fun testEmptyPullListShowsNoComics() = runTest {
        // Given / When: nothing followed yet
        val vm = viewModel(listOf(dcComic, imageComic))

        // Then
        assertTrue(vm.readyComicBooks().isEmpty())
        assertFalse(vm.state.value.hasComicBooks, "The empty state must show, not a blank list")
    }

    @Test
    fun testEntriesAreSortedByDisplayName() = runTest {
        // Given
        pullListRepository.entries.value = listOf(imageSeriesOnPullList, PullListEntry.ByPublisher("Marvel"), dcOnPullList)

        // When
        val vm = viewModel(emptyList())

        // Then
        assertEquals(listOf("DC Comics", "Marvel", "Series 2 (Image Comics)"), vm.state.value.entries.map { it.displayName })
    }

    @Test
    fun testShowsLoadingWhileWeekIsLoading() = runTest {
        // Given: Metron is slow to answer
        val gate = CompletableDeferred<Unit>()
        catalogRepository.gatesByWeekStart[THIS_WEEK.start] = gate
        pullListRepository.entries.value = listOf(dcOnPullList)

        // When
        val vm = viewModel(listOf(dcComic))

        // Then
        assertEquals(Loadable.Loading, vm.state.value.comicBooks)
        assertFalse(vm.state.value.hasComicBooks)
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(listOf(dcComic), vm.readyComicBooks())
    }

    @Test
    fun testLookupFailureShowsFailedWithMessage() = runTest {
        // Given: roaming without Tailscale
        catalogRepository.releasesError = ApplicationError.Offline

        // When
        val vm = viewModel(listOf(dcComic))

        // Then
        assertEquals(Loadable.Failed(ApplicationError.Offline.toUiMessage()), vm.state.value.comicBooks)
    }

    @Test
    fun testOpeningThePullListTakesTheAccountsLatest() = runTest {
        // When
        viewModel(listOf(dcComic))

        // Then: another device may have changed it
        assertEquals(1, pullListRepository.refreshes)
    }

    @Test
    fun testRefreshTakesTheAccountsLatestAgain() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic))

        // When
        vm.refresh()

        // Then
        assertEquals(2, pullListRepository.refreshes)
    }

    @Test
    fun testFetchesReleasesOnlyForPublishersOnThePullList() = runTest {
        // Given
        pullListRepository.entries.value = listOf(dcOnPullList, imageSeriesOnPullList)

        // When
        viewModel(listOf(dcComic, imageComic))

        // Then
        assertEquals(listOf(setOf("DC Comics", "Image Comics")), catalogRepository.requestedPublishers)
    }

    @Test
    fun testAddingANewPublisherFetchesItsReleases() = runTest {
        // Given
        pullListRepository.entries.value = listOf(dcOnPullList)
        val vm = viewModel(listOf(dcComic, dynamiteComic))

        // When
        pullListRepository.addToPullList(PullListEntry.ByPublisher("Dynamite Entertainment"))

        // Then
        assertEquals(listOf(setOf("DC Comics"), setOf("DC Comics", "Dynamite Entertainment")), catalogRepository.requestedPublishers)
        assertEquals(setOf(dcComic, dynamiteComic), vm.readyComicBooks().toSet())
    }

    @Test
    fun testEditsWithinFollowedPublishersReFilterWithoutRefetching() = runTest {
        // Given
        val dcSeries = PullListEntry.BySeries(dcComic.series.id, "Series 1", "DC Comics", fromIssue = "1")
        pullListRepository.entries.value = listOf(dcSeries)
        val vm = viewModel(listOf(dcComic))
        val excludingDcSeries = PullListEntry.ByPublisher("DC Comics", listOf(SeriesExclusion(dcComic.series.id, "Series 1")))

        // When: a range narrowed out and a publisher-wide entry that excludes the same title
        pullListRepository.entries.value = listOf(dcSeries.copy(fromIssue = "2"), excludingDcSeries)

        // Then
        assertTrue(vm.readyComicBooks().isEmpty())
        assertEquals(
            1,
            catalogRepository.requestedWeeks.size,
            "Pull list edits that keep the same publishers must re-filter the loaded week, not hit Metron's rate limit",
        )
    }

    @Test
    fun testAddSeriesShowsThatSeriesOnly() = runTest {
        // Given: nothing from Image followed
        val vm = viewModel(listOf(imageComic, Fixtures.comicBook(4, Fixtures.imageComicsComicBookPublisher)))

        // When
        vm.addSeries(imageSeriesOnPullList)

        // Then: only the followed series shows, not every Image book
        assertEquals(listOf(imageSeriesOnPullList), vm.state.value.entries)
        assertEquals(listOf(imageComic), vm.readyComicBooks())
    }

    @Test
    fun testRemoveHidesThatEntrysComics() = runTest {
        // Given
        pullListRepository.entries.value = listOf(dcOnPullList, imageSeriesOnPullList)
        val vm = viewModel(listOf(dcComic, imageComic))

        // When
        vm.remove(dcOnPullList)

        // Then
        assertEquals(listOf<PullListEntry>(imageSeriesOnPullList), vm.state.value.entries)
        assertEquals(listOf(imageComic), vm.readyComicBooks())
    }

    @Test
    fun testExcludeSeriesHidesItAndCanBeUndone() = runTest {
        // Given: DC followed whole, and the Image comic's series followed on its own
        pullListRepository.entries.value = listOf(dcOnPullList, imageSeriesOnPullList)
        val vm = viewModel(listOf(dcComic, imageComic))

        // When
        val dcEdit = vm.excludeSeries(dcComic)
        val imageEdit = vm.excludeSeries(imageComic)

        // Then: DC stays followed but without that title; the Image series entry is gone
        val dcWithoutSeries = PullListEntry.ByPublisher("DC Comics", listOf(SeriesExclusion(dcComic.series.id, dcComic.series.displayName)))
        assertEquals(PullListEdit(removed = listOf(dcOnPullList), added = listOf(dcWithoutSeries)), dcEdit)
        assertEquals(PullListEdit(removed = listOf(imageSeriesOnPullList), added = emptyList()), imageEdit)
        assertEquals(listOf<PullListEntry>(dcWithoutSeries), vm.state.value.entries)
        assertTrue(vm.readyComicBooks().isEmpty())

        // When
        vm.undo(imageEdit!!)
        vm.undo(dcEdit!!)

        // Then
        assertEquals(setOf(dcOnPullList, imageSeriesOnPullList), vm.state.value.entries.toSet())
        assertEquals(setOf(dcComic, imageComic), vm.readyComicBooks().toSet())
    }

    @Test
    fun testExcludePublisherDropsEverythingFromIt() = runTest {
        // Given
        val imagePublisher = PullListEntry.ByPublisher("Image Comics")
        pullListRepository.entries.value = listOf(dcOnPullList, imageSeriesOnPullList, imagePublisher)
        val vm = viewModel(listOf(dcComic, imageComic))

        // When
        val edit = vm.excludePublisher(imageComic)

        // Then
        assertEquals(PullListEdit(removed = listOf(imageSeriesOnPullList, imagePublisher), added = emptyList()), edit)
        assertEquals(listOf<PullListEntry>(dcOnPullList), vm.state.value.entries)
        assertEquals(listOf(dcComic), vm.readyComicBooks())
    }

    @Test
    fun testIncludeAgainBringsAnExcludedTitleBack() = runTest {
        // Given
        val dcExclusion = SeriesExclusion(dcComic.series.id, dcComic.series.displayName)
        val otherExclusion = SeriesExclusion(ComicBookSeriesId(99), "Other (2024)")
        val dcWithExclusions = PullListEntry.ByPublisher("DC Comics", listOf(dcExclusion, otherExclusion))
        pullListRepository.entries.value = listOf(dcWithExclusions)
        val vm = viewModel(listOf(dcComic))
        assertTrue(vm.readyComicBooks().isEmpty())

        // When
        vm.includeAgain(dcWithExclusions, dcExclusion)

        // Then
        assertEquals(listOf<PullListEntry>(PullListEntry.ByPublisher("DC Comics", listOf(otherExclusion))), vm.state.value.entries)
        assertEquals(listOf(dcComic), vm.readyComicBooks())
    }

    @Test
    fun testExcludingSomethingNotOnThePullListChangesNothing() = runTest {
        // Given
        pullListRepository.entries.value = listOf(dcOnPullList)
        val vm = viewModel(listOf(dcComic))

        // When
        val edit = vm.excludePublisher(dynamiteComic)

        // Then
        assertEquals(null, edit)
        assertEquals(listOf<PullListEntry>(dcOnPullList), vm.state.value.entries)
    }

    @Test
    fun testToggleCheckMarksComicPickedUpForCurrentWeek() = runTest {
        // Given
        pullListRepository.entries.value = listOf(dcOnPullList)
        val vm = viewModel(listOf(dcComic))

        // When
        vm.toggleCheck(dcComic.id)

        // Then
        assertEquals(listOf(THIS_WEEK.start to dcComic.id), pullListRepository.pickUpToggles)
        assertEquals(setOf(dcComic.id), vm.state.value.checkedComicIds)

        // When: tapped again to undo
        vm.toggleCheck(dcComic.id)

        // Then
        assertTrue(vm.state.value.checkedComicIds.isEmpty())
    }

    @Test
    fun testToggleSkipMarksComicSkippedForCurrentWeek() = runTest {
        // Given
        pullListRepository.entries.value = listOf(dcOnPullList)
        val vm = viewModel(listOf(dcComic))

        // When
        vm.toggleSkip(dcComic.id)

        // Then
        assertEquals(listOf(THIS_WEEK.start to dcComic.id), pullListRepository.skipToggles)
        assertEquals(setOf(dcComic.id), vm.state.value.skippedComicIds)
        assertTrue(vm.state.value.checkedComicIds.isEmpty(), "Skipping is not the same as picking up")
    }

    @Test
    fun testPickUpsAndSkipsAreScopedToTheirWeek() = runTest {
        // Given: one comic picked up and one skipped this week
        val vm = viewModel(listOf(dcComic, dynamiteComic))
        vm.toggleCheck(dcComic.id)
        vm.toggleSkip(dynamiteComic.id)

        // When: moving to next week
        vm.nextWeek()

        // Then: next week starts clean
        assertTrue(vm.state.value.checkedComicIds.isEmpty())
        assertTrue(vm.state.value.skippedComicIds.isEmpty())

        // When: coming back
        vm.previousWeek()

        // Then: this week's marks are still there
        assertEquals(setOf(dcComic.id), vm.state.value.checkedComicIds)
        assertEquals(setOf(dynamiteComic.id), vm.state.value.skippedComicIds)
    }

    @Test
    fun testNextWeekLoadsFollowingWeek() = runTest {
        // Given: next week has different books
        pullListRepository.entries.value = listOf(dcOnPullList)
        val nextWeekDcComic = Fixtures.comicBook(5, Fixtures.dcComicBookPublisher)
        catalogRepository.comicBooksByWeekStart[NEXT_WEEK.start] = listOf(nextWeekDcComic)
        val vm = viewModel(listOf(dcComic))

        // When
        vm.nextWeek()

        // Then
        assertEquals(NEXT_WEEK, vm.state.value.week)
        assertEquals(listOf(THIS_WEEK, NEXT_WEEK), catalogRepository.requestedWeeks)
        assertEquals(listOf(nextWeekDcComic), vm.readyComicBooks())
    }

    @Test
    fun testPreviousWeekLoadsPrecedingWeek() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic))

        // When
        vm.previousWeek()

        // Then
        assertEquals(PREVIOUS_WEEK, vm.state.value.week)
        assertEquals(listOf(THIS_WEEK, PREVIOUS_WEEK), catalogRepository.requestedWeeks)
    }

    @Test
    fun testWeekNavigationShowsLoadingInsteadOfPreviousWeeksComics() = runTest {
        // Given: this week is on screen, and next week is slow to load
        pullListRepository.entries.value = listOf(dcOnPullList)
        val vm = viewModel(listOf(dcComic))
        catalogRepository.gatesByWeekStart[NEXT_WEEK.start] = CompletableDeferred()

        // When
        vm.nextWeek()

        // Then: this week's books must not appear under next week's heading
        assertEquals(NEXT_WEEK, vm.state.value.week)
        assertEquals(Loadable.Loading, vm.state.value.comicBooks)
    }

    @Test
    fun testStaleWeekResultIsIgnoredAfterNavigatingAway() = runTest {
        // Given: the previous week is slow to load
        pullListRepository.entries.value = listOf(dcOnPullList)
        val previousWeekDcComic = Fixtures.comicBook(6, Fixtures.dcComicBookPublisher)
        catalogRepository.comicBooksByWeekStart[PREVIOUS_WEEK.start] = listOf(previousWeekDcComic)
        catalogRepository.comicBooksByWeekStart[THIS_WEEK.start] = listOf(dcComic)
        val vm = viewModel(emptyList())
        val previousWeekGate = CompletableDeferred<Unit>()
        catalogRepository.gatesByWeekStart[PREVIOUS_WEEK.start] = previousWeekGate

        // When: the user taps back, then forward again before the previous week arrives
        vm.previousWeek()
        vm.nextWeek()
        previousWeekGate.complete(Unit)
        testScheduler.runCurrent()

        // Then
        assertEquals(THIS_WEEK, vm.state.value.week)
        assertEquals(
            listOf(dcComic),
            vm.readyComicBooks(),
            "A slow response for a week the user already left must be dropped, not shown under the wrong week",
        )
    }

    @Test
    fun testCheckOffByUpcMatchesExactIssueUsingSupplement() = runTest {
        // Given: issues #1 and #2 of a monthly share the 12-digit code and differ only in the 5-digit add-on
        val issue1 = dcComic.copy(upc = "75960609558200111")
        val issue2 = Fixtures.comicBook(4, Fixtures.dcComicBookPublisher).copy(upc = "75960609558200211")
        pullListRepository.entries.value = listOf(dcOnPullList)
        val vm = viewModel(listOf(issue1, issue2))

        // When: scanning issue #2
        val result = vm.checkOffByUpc("759606095582", "00211")

        // Then: issue #2 is checked off, not whichever issue happens to come first
        assertEquals(UpcScanResult.CHECKED, result)
        assertEquals(setOf(issue2.id), vm.state.value.checkedComicIds)
    }

    @Test
    fun testCheckOffByUpcFallsBackToMainCodeWhenScannerMissesSupplement() = runTest {
        // Given: Metron stores the full 17-digit UPC, but the scanner only read the 12-digit main code
        val titanStyleComic = dynamiteComic.copy(upc = "72513025474200111")
        pullListRepository.entries.value = listOf(PullListEntry.ByPublisher("Dynamite Entertainment"))
        val vm = viewModel(listOf(titanStyleComic))

        // When
        val result = vm.checkOffByUpc("725130254742")

        // Then
        assertEquals(UpcScanResult.CHECKED, result)
        assertEquals(setOf(titanStyleComic.id), vm.state.value.checkedComicIds)
    }

    @Test
    fun testCheckOffByUpcIgnoresLeadingZeros() = runTest {
        // Given: Metron stores the UPC zero-padded to EAN-13 style
        val paddedUpcComic = dcComic.copy(upc = "075960609558200111")
        val vm = viewModel(listOf(paddedUpcComic))

        // When: the scanner returns the unpadded code
        val result = vm.checkOffByUpc("759606095582", "00111")

        // Then
        assertEquals(UpcScanResult.CHECKED, result)
        assertEquals(listOf(THIS_WEEK.start to paddedUpcComic.id), pullListRepository.pickUpToggles)
    }

    @Test
    fun testCheckOffByUpcNotFoundWhenNoComicMatches() = runTest {
        // Given: this week's comic has a different UPC, and one has no UPC at all
        val vm = viewModel(listOf(dcComic.copy(upc = "75960609558200111"), imageComic))

        // When
        val result = vm.checkOffByUpc("123456789012", "00111")

        // Then
        assertEquals(UpcScanResult.NOT_FOUND, result)
        assertTrue(pullListRepository.pickUpToggles.isEmpty())
    }

    @Test
    fun testCheckOffByUpcNotReadyWhileWeekIsLoading() = runTest {
        // Given: the week hasn't loaded yet
        catalogRepository.gatesByWeekStart[THIS_WEEK.start] = CompletableDeferred()
        val vm = viewModel(listOf(dcComic.copy(upc = "75960609558200111")))

        // When
        val result = vm.checkOffByUpc("759606095582", "00111")

        // Then: the screen can tell the user to wait, rather than "not found"
        assertEquals(UpcScanResult.NOT_READY, result)
        assertTrue(pullListRepository.pickUpToggles.isEmpty())
    }

    @Test
    fun testCheckOffByUpcNotReadyAfterLookupFailure() = runTest {
        // Given
        catalogRepository.releasesError = ApplicationError.Offline
        val vm = viewModel(listOf(dcComic.copy(upc = "75960609558200111")))

        // When
        val result = vm.checkOffByUpc("759606095582", "00111")

        // Then
        assertEquals(UpcScanResult.NOT_READY, result)
    }

    @Test
    fun testCheckOffByUpcTogglesForCurrentWeek() = runTest {
        // Given: browsing next week
        val comic = dcComic.copy(upc = "75960609558200111")
        val vm = viewModel(listOf(comic))
        vm.nextWeek()

        // When
        vm.checkOffByUpc("759606095582", "00111")

        // Then: recorded against the week on screen, not the week the app opened on
        assertEquals(listOf(NEXT_WEEK.start to comic.id), pullListRepository.pickUpToggles)
    }

    private companion object {
        /** Sunday-to-Saturday weeks around the clock's Wednesday, 2024-10-02. */
        val THIS_WEEK = ComicBookReleaseWeek(CalendarDate(2024, 9, 29), CalendarDate(2024, 10, 5))
        val PREVIOUS_WEEK = ComicBookReleaseWeek(CalendarDate(2024, 9, 22), CalendarDate(2024, 9, 28))
        val NEXT_WEEK = ComicBookReleaseWeek(CalendarDate(2024, 10, 6), CalendarDate(2024, 10, 12))
    }
}
