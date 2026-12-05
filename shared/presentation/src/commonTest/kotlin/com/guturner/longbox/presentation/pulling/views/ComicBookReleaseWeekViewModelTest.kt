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
class ComicBookReleaseWeekViewModelTest {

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

    /** Observable library; tests swap [entries] to simulate scans resolving. */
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

    private val clock = Clock { CalendarDate(2024, 10, 2) } // a Wednesday: new comic book day

    private val catalogRepository = RecordingComicBookCatalogRepository()
    private val comicBookCollectionRepository = ObservableComicBookCollectionRepository()

    @BeforeTest
    fun setup() { Dispatchers.setMain(UnconfinedTestDispatcher()) }

    @AfterTest
    fun tearDown() { Dispatchers.resetMain() }

    private fun viewModel(comics: List<ComicBook>): ComicBookReleaseWeekViewModel {
        catalogRepository.comicBooks = comics
        val useCase = LookupWeeklyPullListUseCase(catalogRepository, clock)
        return ComicBookReleaseWeekViewModel(useCase, comicBookCollectionRepository, clock)
    }

    /** ownedComicBookIds is WhileSubscribed: it only tracks the library while a screen is collecting it. */
    private fun TestScope.subscribeToOwnedComicBookIds(vm: ComicBookReleaseWeekViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.ownedComicBookIds.collect {} }
    }

    @Test
    fun testInitialStateShowsOnlyFollowedPublishers() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic))

        // When
        val state = vm.state.value

        // Then
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(state.comicBooks)
        assertEquals(listOf(dcComic), ready.value) // Image is not in DEFAULT_PULL_LIST_PUBLISHERS
        assertEquals(DEFAULT_PULL_LIST_PUBLISHERS, state.enabledPublishers)
    }

    @Test
    fun testInitLoadsWeekContainingToday() = runTest {
        // Given / When
        val vm = viewModel(listOf(dcComic))

        // Then: the Sunday-to-Saturday week around today's Wednesday, fetched exactly once
        assertEquals(THIS_WEEK, vm.state.value.week)
        assertEquals(listOf(THIS_WEEK), catalogRepository.requestedWeeks)
    }

    @Test
    fun testShowsLoadingWhileWeekIsLoading() = runTest {
        // Given: Metron is slow to answer
        val gate = CompletableDeferred<Unit>()
        catalogRepository.gatesByWeekStart[THIS_WEEK.start] = gate

        // When
        val vm = viewModel(listOf(dcComic))

        // Then
        assertEquals(Loadable.Loading, vm.state.value.comicBooks)
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertIs<Loadable.Ready<List<ComicBook>>>(vm.state.value.comicBooks)
    }

    @Test
    fun testAvailablePublishersListsAllFromWeek() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic, dynamiteComic))

        // When
        val available = vm.state.value.availablePublishers

        // Then
        assertTrue("DC Comics" in available)
        assertTrue("Image Comics" in available)
        assertTrue("Dynamite Entertainment" in available)
    }

    @Test
    fun testAvailablePublishersAreDistinctAndSorted() = runTest {
        // Given: two DC books in the same week
        val secondDcComic = Fixtures.comicBook(4, Fixtures.dcComicBookPublisher)

        // When
        val vm = viewModel(listOf(imageComic, dcComic, dynamiteComic, secondDcComic))

        // Then: one checkbox per publisher, alphabetical
        assertEquals(listOf("DC Comics", "Dynamite Entertainment", "Image Comics"), vm.state.value.availablePublishers)
    }

    @Test
    fun testAllComicBooksKeepsUnfilteredWeek() = runTest {
        // Given / When
        val vm = viewModel(listOf(dcComic, imageComic))

        // Then: unfollowed publishers are hidden but kept, so toggling them on needs no network call
        assertEquals(setOf(dcComic, imageComic), vm.state.value.allComicBooks.toSet())
    }

    @Test
    fun testLookupFailureShowsFailedWithMessage() = runTest {
        // Given: roaming without Tailscale
        catalogRepository.releasesError = ApplicationError.Offline

        // When
        val vm = viewModel(listOf(dcComic))

        // Then
        val state = vm.state.value
        assertEquals(Loadable.Failed(ApplicationError.Offline.toUiMessage()), state.comicBooks)
        assertTrue(state.availablePublishers.isEmpty())
        assertTrue(state.allComicBooks.isEmpty())
    }

    @Test
    fun testTogglePublisherRemovesItFromFilter() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, dynamiteComic))

        // When — both start enabled (both in DEFAULT_PULL_LIST_PUBLISHERS); remove DC
        vm.togglePublisher("DC Comics")
        val state = vm.state.value

        // Then
        assertFalse("DC Comics" in state.enabledPublishers)
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(state.comicBooks)
        assertEquals(listOf(dynamiteComic), ready.value)
    }

    @Test
    fun testTogglePublisherAddsItBack() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic))

        // When — add Image (not in defaults)
        vm.togglePublisher("Image Comics")
        val state = vm.state.value

        // Then
        assertTrue("Image Comics" in state.enabledPublishers)
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(state.comicBooks)
        val ids = ready.value.map { it.id }.toSet()
        assertTrue(dcComic.id in ids)
        assertTrue(imageComic.id in ids)
    }

    @Test
    fun testTogglePublisherTwiceRestoresOriginalSet() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic))
        val originalEnabled = vm.state.value.enabledPublishers

        // When
        vm.togglePublisher("DC Comics")
        vm.togglePublisher("DC Comics")

        // Then
        assertEquals(originalEnabled, vm.state.value.enabledPublishers)
    }

    @Test
    fun testUncheckingEveryPublisherShowsWholeWeek() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic, dynamiteComic))

        // When: every default publisher is unchecked
        DEFAULT_PULL_LIST_PUBLISHERS.forEach { vm.togglePublisher(it) }

        // Then: an empty filter means "show all", not "show nothing"
        assertTrue(vm.state.value.enabledPublishers.isEmpty())
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(vm.state.value.comicBooks)
        assertEquals(setOf(dcComic, imageComic, dynamiteComic), ready.value.toSet())
    }

    @Test
    fun testTogglePublisherFiltersWithoutRefetching() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic))

        // When
        vm.togglePublisher("Image Comics")
        vm.togglePublisher("DC Comics")

        // Then
        assertEquals(1, catalogRepository.requestedWeeks.size,
            "Publisher toggles must filter the cached week client-side, not hit Metron's rate limit")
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
    fun testNextWeekLoadsFollowingWeek() = runTest {
        // Given: next week's solicitations are different books
        catalogRepository.comicBooksByWeekStart[NEXT_WEEK.start] = listOf(dynamiteComic)
        val vm = viewModel(listOf(dcComic))

        // When
        vm.nextWeek()

        // Then
        assertEquals(NEXT_WEEK, vm.state.value.week)
        assertEquals(listOf(THIS_WEEK, NEXT_WEEK), catalogRepository.requestedWeeks)
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(vm.state.value.comicBooks)
        assertEquals(listOf(dynamiteComic), ready.value)
    }

    @Test
    fun testWeekNavigationShowsLoadingInsteadOfPreviousWeeksComics() = runTest {
        // Given: this week is on screen, and next week is slow to load
        val vm = viewModel(listOf(dcComic))
        catalogRepository.gatesByWeekStart[NEXT_WEEK.start] = CompletableDeferred()

        // When
        vm.nextWeek()

        // Then: last week's books must not appear under next week's heading
        assertEquals(NEXT_WEEK, vm.state.value.week)
        assertEquals(Loadable.Loading, vm.state.value.comicBooks)
        assertTrue(vm.state.value.allComicBooks.isEmpty())
    }

    @Test
    fun testStaleWeekResultIsIgnoredAfterNavigatingAway() = runTest {
        // Given: the previous week is slow to load
        catalogRepository.comicBooksByWeekStart[PREVIOUS_WEEK.start] = listOf(imageComic)
        catalogRepository.comicBooksByWeekStart[THIS_WEEK.start] = listOf(dcComic)
        val vm = viewModel(emptyList())
        val previousWeekGate = CompletableDeferred<Unit>()
        catalogRepository.gatesByWeekStart[PREVIOUS_WEEK.start] = previousWeekGate

        // When: the user taps back, then forward again before the previous week arrives
        vm.previousWeek()
        vm.nextWeek()
        previousWeekGate.complete(Unit)
        testScheduler.runCurrent()

        // Then: the late response for the previous week doesn't overwrite this week
        assertEquals(THIS_WEEK, vm.state.value.week)
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(vm.state.value.comicBooks)
        assertEquals(listOf(dcComic), ready.value,
            "A slow response for a week the user already left must be dropped, not shown under the wrong week")
    }

    @Test
    fun testNavigatingAfterFailureRecovers() = runTest {
        // Given: this week failed to load
        catalogRepository.releasesError = ApplicationError.Offline
        val vm = viewModel(listOf(dcComic))
        assertIs<Loadable.Failed>(vm.state.value.comicBooks)

        // When: back online, the user moves to next week
        catalogRepository.releasesError = null
        vm.nextWeek()

        // Then
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(vm.state.value.comicBooks)
        assertEquals(listOf(dcComic), ready.value)
    }

    @Test
    fun testPublisherFilterPersistsAcrossWeekNavigation() = runTest {
        // Given
        val vm = viewModel(listOf(dcComic, imageComic))
        vm.togglePublisher("Image Comics") // add Image to the enabled set

        // When
        vm.previousWeek()

        // Then — filter carries over to the new week
        assertTrue("Image Comics" in vm.state.value.enabledPublishers)
    }

    @Test
    fun testPublisherFilterIsAppliedToNewlyLoadedWeek() = runTest {
        // Given: DC unchecked this week
        val vm = viewModel(listOf(dcComic, dynamiteComic))
        vm.togglePublisher("DC Comics")

        // When
        vm.nextWeek()

        // Then: next week arrives already filtered
        val ready = assertIs<Loadable.Ready<List<ComicBook>>>(vm.state.value.comicBooks)
        assertEquals(listOf(dynamiteComic), ready.value)
    }

    @Test
    fun testOwnedComicBookIdsReflectResolvedCollectionEntries() = runTest {
        // Given: one owned comic, plus a scan the catalog hasn't resolved yet
        comicBookCollectionRepository.entries.value = listOf(
            entry("e1", dcComic),
            entry("e2", comicBook = null, state = ComicBookCollectionEntryLifecycleState.PENDING),
        )
        val vm = viewModel(listOf(dcComic, dynamiteComic))

        // When
        subscribeToOwnedComicBookIds(vm)

        // Then: only resolved comics can be marked "owned" on the release list
        assertEquals(setOf(dcComic.id), vm.ownedComicBookIds.value)
    }

    @Test
    fun testOwnedComicBookIdsCountMultipleCopiesOnce() = runTest {
        // Given: Cover A and a variant of the same issue
        comicBookCollectionRepository.entries.value = listOf(entry("e1", dcComic), entry("e2", dcComic))
        val vm = viewModel(listOf(dcComic))

        // When
        subscribeToOwnedComicBookIds(vm)

        // Then
        assertEquals(setOf(dcComic.id), vm.ownedComicBookIds.value)
    }

    @Test
    fun testOwnedComicBookIdsUpdateWhenCollectionChanges() = runTest {
        // Given: browsing this week's releases, owning none
        val vm = viewModel(listOf(dcComic, dynamiteComic))
        subscribeToOwnedComicBookIds(vm)
        assertTrue(vm.ownedComicBookIds.value.isEmpty())

        // When: the user scans a book from the list at the shop
        comicBookCollectionRepository.entries.value = listOf(entry("e1", dynamiteComic))

        // Then
        assertEquals(setOf(dynamiteComic.id), vm.ownedComicBookIds.value,
            "The release list must mark a newly-scanned comic as owned without being reopened")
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
