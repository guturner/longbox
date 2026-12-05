package com.guturner.longbox.presentation.pulling.views

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.pulling.constants.DEFAULT_PULL_LIST_PUBLISHERS
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.pulling.usecases.LookupWeeklyPullListUseCase
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.toUiMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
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

    /**
     * In-memory pull list that behaves like the local key-value store: entries, pick-ups and skips
     * are observable, pick-ups and skips are kept per week, and every toggle is recorded.
     */
    private class InMemoryPullListRepository : PullListRepository {
        val entries = MutableStateFlow(emptyList<PullListEntry>())
        val pickUpToggles = mutableListOf<Pair<CalendarDate, ComicBookId>>()
        val skipToggles = mutableListOf<Pair<CalendarDate, ComicBookId>>()
        private val pickUpsByWeekStart = mutableMapOf<CalendarDate, MutableStateFlow<Set<ComicBookId>>>()
        private val skipsByWeekStart = mutableMapOf<CalendarDate, MutableStateFlow<Set<ComicBookId>>>()

        private fun pickUps(weekStart: CalendarDate) = pickUpsByWeekStart.getOrPut(weekStart) { MutableStateFlow(emptySet()) }
        private fun skips(weekStart: CalendarDate) = skipsByWeekStart.getOrPut(weekStart) { MutableStateFlow(emptySet()) }

        override fun observePullList(): Flow<List<PullListEntry>> = entries
        override suspend fun addToPullList(entry: PullListEntry) = entries.update { if (entry in it) it else it + entry }
        override suspend fun removeFromPullList(entry: PullListEntry) = entries.update { it - entry }
        override suspend fun isComicBookOnPullList(comicBook: ComicBook): Boolean = entries.value.any { it.matches(comicBook) }
        override fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>> = pickUps(weekStart)
        override suspend fun togglePickedUp(weekStart: CalendarDate, comicBookId: ComicBookId) {
            pickUpToggles += weekStart to comicBookId
            pickUps(weekStart).update { if (comicBookId in it) it - comicBookId else it + comicBookId }
        }
        override fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>> = skips(weekStart)
        override suspend fun toggleSkipped(weekStart: CalendarDate, comicBookId: ComicBookId) {
            skipToggles += weekStart to comicBookId
            skips(weekStart).update { if (comicBookId in it) it - comicBookId else it + comicBookId }
        }
    }

    /**
     * Records every week the catalog is asked for. Returns [comicBooks] for any week unless
     * [comicBooksByWeekStart] has an entry for it; set [releasesError] to make lookups fail, and
     * add a gate to [gatesByWeekStart] to hold that week's lookup in flight.
     */
    private class RecordingComicBookCatalogRepository : ComicBookCatalogRepository {
        var comicBooks = emptyList<ComicBook>()
        val comicBooksByWeekStart = mutableMapOf<CalendarDate, List<ComicBook>>()
        val gatesByWeekStart = mutableMapOf<CalendarDate, CompletableDeferred<Unit>>()
        val requestedWeeks = mutableListOf<ComicBookReleaseWeek>()
        var releasesError: ApplicationError? = null

        override suspend fun findComicBookReleasesInRange(from: CalendarDate, to: CalendarDate): Result<List<ComicBook>> {
            requestedWeeks += ComicBookReleaseWeek(from, to)
            gatesByWeekStart[from]?.await()
            releasesError?.let { return Result.Failure(it) }
            return Result.Success(comicBooksByWeekStart[from] ?: comicBooks)
        }
        override suspend fun findComicBookById(id: ComicBookId) = error("not needed")
        override suspend fun findComicBookCreatorById(id: ComicBookCreatorId) = error("not needed")
        override suspend fun findStoryArcById(id: StoryArcId) = error("not needed")
    }

    /** Observable library; feeds the publisher and series pickers. */
    private class ObservableComicBookCollectionRepository : ComicBookCollectionRepository {
        val entries = MutableStateFlow(emptyList<ComicBookCollectionEntry>())
        override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = entries
        override suspend fun refreshComicBookCollection(): Result<Unit> = Result.Success(Unit)
        override suspend fun queueComicBookScan(barcode: ComicBookBarcode, targetContainerId: ContainerId?): Result<ComicBookCollectionEntry> =
            Result.Failure(ApplicationError.Unexpected("stub"))
        override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> = Result.Success(Unit)
    }

    private val dcComic = Fixtures.comicBook(1, Fixtures.dcComicBookPublisher)
    private val imageComic = Fixtures.comicBook(2, Fixtures.imageComicsComicBookPublisher)
    private val dynamiteComic = Fixtures.comicBook(3, Fixtures.dynamiteEntertainmentComicBookPublisher)

    private val dcOnPullList = PullListEntry.ByPublisher("DC Comics")
    private val imageSeriesOnPullList = PullListEntry.BySeries(imageComic.series.id, "Series 2", "Image Comics")

    private val clock = Clock { CalendarDate(2024, 10, 2) } // a Wednesday: new comic book day

    private val pullListRepository = InMemoryPullListRepository()
    private val catalogRepository = RecordingComicBookCatalogRepository()
    private val comicBookCollectionRepository = ObservableComicBookCollectionRepository()

    @BeforeTest
    fun setup() { Dispatchers.setMain(UnconfinedTestDispatcher()) }

    @AfterTest
    fun tearDown() { Dispatchers.resetMain() }

    /**
     * Builds the view model with [comics] released every week, and subscribes to [PullListViewModel.state]
     * the way the screen does — it's WhileSubscribed, so without a collector it never leaves its initial value.
     */
    private fun TestScope.viewModel(comics: List<ComicBook>): PullListViewModel {
        catalogRepository.comicBooks = comics
        val useCase = LookupWeeklyPullListUseCase(catalogRepository, clock)
        val vm = PullListViewModel(pullListRepository, comicBookCollectionRepository, useCase, clock)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
        return vm
    }

    private fun PullListViewModel.readyComicBooks(): List<ComicBook> =
        assertIs<Loadable.Ready<List<ComicBook>>>(state.value.comicBooks).value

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
    fun testAddPublisherShowsItsComicsWithoutRefetching() = runTest {
        // Given
        pullListRepository.entries.value = listOf(dcOnPullList)
        val vm = viewModel(listOf(dcComic, dynamiteComic))

        // When
        vm.addPublisher("Dynamite Entertainment")

        // Then
        assertTrue(PullListEntry.ByPublisher("Dynamite Entertainment") in vm.state.value.entries)
        assertEquals(setOf(dcComic, dynamiteComic), vm.readyComicBooks().toSet())
        assertEquals(1, catalogRepository.requestedWeeks.size,
            "Pull list edits must re-filter the loaded week, not hit Metron's rate limit")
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
    fun testKnownPublishersStartWithDefaults() = runTest {
        // Given / When: an empty library
        val vm = viewModel(emptyList())

        // Then
        assertEquals(DEFAULT_PULL_LIST_PUBLISHERS.sorted(), vm.state.value.knownPublishers)
    }

    @Test
    fun testKnownPublishersAddPublishersFromCollection() = runTest {
        // Given: the library has DC (already a default) and Image (not a default)
        comicBookCollectionRepository.entries.value = listOf(entry("e1", dcComic), entry("e2", imageComic), entry("e3", dcComic))

        // When
        val vm = viewModel(emptyList())

        // Then: defaults plus Image, each once, alphabetical
        assertEquals((DEFAULT_PULL_LIST_PUBLISHERS + "Image Comics").sorted(), vm.state.value.knownPublishers)
    }

    @Test
    fun testSeriesInCollectionAreDistinctAndSorted() = runTest {
        // Given: two copies of one DC series, one Image series, and an unresolved scan
        comicBookCollectionRepository.entries.value = listOf(
            entry("e1", imageComic),
            entry("e2", dcComic),
            entry("e3", dcComic),
            entry("e4", comicBook = null, state = ComicBookCollectionEntryLifecycleState.PENDING),
        )

        // When
        val vm = viewModel(emptyList())

        // Then: one choice per series, labeled with the series' display name (name + start year)
        assertEquals(
            listOf(
                PullListEntry.BySeries(dcComic.series.id, dcComic.series.displayName, "DC Comics"),
                PullListEntry.BySeries(imageComic.series.id, imageComic.series.displayName, "Image Comics"),
            ),
            vm.state.value.seriesInCollection,
        )
    }

    @Test
    fun testPickerDataUpdatesWhenCollectionChanges() = runTest {
        // Given
        val vm = viewModel(emptyList())
        assertTrue(vm.state.value.seriesInCollection.isEmpty())

        // When: a scan resolves in the background
        comicBookCollectionRepository.entries.value = listOf(entry("e1", imageComic))

        // Then
        assertEquals(listOf(imageComic.series.id), vm.state.value.seriesInCollection.map { it.comicBookSeriesId })
        assertTrue("Image Comics" in vm.state.value.knownPublishers)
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
        assertEquals(listOf(dcComic), vm.readyComicBooks(),
            "A slow response for a week the user already left must be dropped, not shown under the wrong week")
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

        fun entry(
            id: String,
            comicBook: ComicBook?,
            state: ComicBookCollectionEntryLifecycleState = ComicBookCollectionEntryLifecycleState.IN_STACK,
        ) = ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId(id),
            scannedBarcode = "75960609558200111",
            state = state,
            comicBook = comicBook,
            ownedCoverName = null,
            addedAtEpochMillis = 0,
        )
    }
}
