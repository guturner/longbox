package com.guturner.longbox.presentation.collecting.views

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveComicBookFromCollectionUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSort
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.BoxItem
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.SearchSuggestion
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.domain.sorting.usecases.MoveComicBooksToContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.SaveComicBookDividerUseCase
import com.guturner.longbox.domain.sorting.usecases.ViewComicBookCollectionUseCase
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.presentation.Fixtures
import com.guturner.longbox.presentation.MockAsyncTaskRunnerRepository
import com.guturner.longbox.presentation.MockComicBookCollectionRepository
import com.guturner.longbox.presentation.MockContainerRepository
import com.guturner.longbox.presentation.MockSyncRepository
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.common.toUiMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ComicBookCollectionViewModelTest {

    private val mainDispatcher = UnconfinedTestDispatcher()
    private val comicBookCollectionRepository = MockComicBookCollectionRepository()
    private val containerRepository = MockContainerRepository()
    private val syncRepository = MockSyncRepository()
    private val taskRunner = MockAsyncTaskRunnerRepository()
    private lateinit var viewModel: ComicBookCollectionViewModel

    private val dcComicBook = Fixtures.comicBook(1, Fixtures.dcComicBookPublisher)
    private val imageComicBook = Fixtures.comicBook(2, Fixtures.imageComicsComicBookPublisher)
    private val dynamiteComicBook = Fixtures.comicBook(3, Fixtures.dynamiteEntertainmentComicBookPublisher)

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(mainDispatcher)
        viewModel = newViewModel(containerRepository)
    }

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun newViewModel(containerRepository: ContainerRepository?) = ComicBookCollectionViewModel(
        viewComicBookCollectionUseCase = ViewComicBookCollectionUseCase(comicBookCollectionRepository),
        refreshComicBookCollectionUseCase = RefreshComicBookCollectionUseCase(comicBookCollectionRepository),
        removeComicBookFromCollectionUseCase = RemoveComicBookFromCollectionUseCase(comicBookCollectionRepository),
        syncRepository = syncRepository,
        containerRepository = containerRepository,
        checkContainerRoomUseCase = containerRepository?.let { CheckContainerRoomUseCase(comicBookCollectionRepository, it) },
        moveComicBooksToContainerUseCase = containerRepository?.let { MoveComicBooksToContainerUseCase(it, taskRunner) },
    )

    /** Makes [C1] a short box (150 comics) holding [count] comics. */
    private fun givenC1IsAShortBoxHolding(count: Int) {
        containerRepository.containers.value = listOf(Fixtures.container(C1.value, kind = ContainerKind.SHORT_BOX, name = "Short Box 1", entryCount = count))
        comicBookCollectionRepository.entries.value = Fixtures.entriesIn(C1, count) +
            listOf(E1, E2).map { Fixtures.comicBookCollectionEntry(it, dcComicBook) }
    }

    private fun displayedIds() = viewModel.state.value.comicBookCollectionEntries.map { it.id }

    private fun advancePastPollInterval() {
        mainDispatcher.scheduler.advanceTimeBy(POLL_INTERVAL_MS)
        mainDispatcher.scheduler.runCurrent()
    }

    @Test
    fun testInitRefreshesCollection() {
        // Given / When: the view model was created in setup()

        // Then: the library is re-synced once on open, and the spinner is off again
        assertEquals(
            1,
            comicBookCollectionRepository.refreshCount,
            "Opening the library must refresh once so the user sees the latest server state",
        )
        assertFalse(viewModel.state.value.isRefreshing)
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun testStateReflectsRepositoryEntriesAndCounts() {
        // Given: two resolved comics and one scan still waiting on the catalog
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook),
            Fixtures.comicBookCollectionEntry(E3, state = ComicBookCollectionEntryLifecycleState.PENDING),
        )

        // Then
        val state = viewModel.state.value
        assertEquals(3, state.comicBookCollectionEntries.size)
        assertEquals(3, state.totalInCollection)
        assertEquals(1, state.pendingCount)
        assertEquals(listOf("DC Comics", "Image Comics"), state.facets.publishers.map { it.label }.sorted())
    }

    @Test
    fun testIsRefreshingWhileRefreshIsInFlight() {
        // Given: the server is slow to answer
        val gate = CompletableDeferred<Unit>()
        comicBookCollectionRepository.refreshGate = gate

        // When
        viewModel.refresh()

        // Then: the spinner shows until the refresh completes
        assertTrue(viewModel.state.value.isRefreshing)
        gate.complete(Unit)
        mainDispatcher.scheduler.runCurrent()
        assertFalse(viewModel.state.value.isRefreshing)
    }

    @Test
    fun testRefreshFailureShowsMessage() {
        // Given: roaming without Tailscale
        comicBookCollectionRepository.refreshError = ApplicationError.Offline

        // When
        viewModel.refresh()

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), viewModel.state.value.message)
        assertFalse(viewModel.state.value.isRefreshing, "A failed refresh must not leave the spinner running")
    }

    @Test
    fun testSuccessfulRefreshClearsPreviousFailureMessage() {
        // Given: a failed refresh left an error on screen
        comicBookCollectionRepository.refreshError = ApplicationError.Offline
        viewModel.refresh()

        // When: back on the home network, refresh again
        comicBookCollectionRepository.refreshError = null
        viewModel.refresh()

        // Then
        assertNull(viewModel.state.value.message, "A stale offline error must clear once the server answers")
    }

    @Test
    fun testDismissMessageClearsMessage() {
        // Given
        comicBookCollectionRepository.refreshError = ApplicationError.Unauthorized
        viewModel.refresh()

        // When
        viewModel.dismissMessage()

        // Then
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun testSyncStateFlowsIntoState() {
        // When: the device leaves the home network with two changes queued
        val roaming = SyncState(isServerReachable = false, pendingChanges = 2, lastSyncedAtEpochMillis = 1_000L)
        syncRepository.state.value = roaming

        // Then
        assertEquals(roaming, viewModel.state.value.sync)
        assertTrue(viewModel.state.value.syncBanner!!.contains("2 change(s) queued"))
    }

    @Test
    fun testPollsWhilePendingScansResolveServerSide() {
        // Given: a scan the server is still looking up in the catalog
        val before = comicBookCollectionRepository.refreshCount
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, state = ComicBookCollectionEntryLifecycleState.PENDING))

        // When / Then: refreshes once per poll interval
        advancePastPollInterval()
        assertEquals(before + 1, comicBookCollectionRepository.refreshCount)
        advancePastPollInterval()
        assertEquals(before + 2, comicBookCollectionRepository.refreshCount)

        // When: the catalog lookup resolves
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, dcComicBook))
        advancePastPollInterval()

        // Then: polling stops
        assertEquals(
            before + 2,
            comicBookCollectionRepository.refreshCount,
            "Polling must stop once nothing is pending, or the app hammers the server forever",
        )
    }

    @Test
    fun testTakesContainerNamesAgainOnceScansResolve() {
        // Given: a scan still being looked up, filed in a box that may name itself after it (FEAT-37)
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, state = ComicBookCollectionEntryLifecycleState.PENDING))
        advancePastPollInterval()
        val before = containerRepository.refreshContainersCount

        // When: the catalog lookup resolves
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, dcComicBook))
        advancePastPollInterval()

        // Then: the containers are fetched again, once
        assertEquals(before + 1, containerRepository.refreshContainersCount)
        advancePastPollInterval()
        assertEquals(before + 1, containerRepository.refreshContainersCount)
    }

    @Test
    fun testDoesNotPollWhileServerIsUnreachable() {
        // Given: roaming; the sync repository's own probe loop handles reconnection
        syncRepository.state.value = SyncState(isServerReachable = false, pendingChanges = 0, lastSyncedAtEpochMillis = null)
        val before = comicBookCollectionRepository.refreshCount
        comicBookCollectionRepository.entries.value = listOf(Fixtures.comicBookCollectionEntry(E1, state = ComicBookCollectionEntryLifecycleState.PENDING))

        // When
        advancePastPollInterval()

        // Then
        assertEquals(before, comicBookCollectionRepository.refreshCount)
    }

    @Test
    fun testDoesNotPollForScansQueuedOnDevice() {
        // Given: a scan still in the device outbox; the server doesn't know about it yet
        val before = comicBookCollectionRepository.refreshCount
        comicBookCollectionRepository.entries.value =
            listOf(Fixtures.comicBookCollectionEntry(E1, state = ComicBookCollectionEntryLifecycleState.PENDING, isQueuedOnDevice = true))

        // When
        advancePastPollInterval()

        // Then
        assertEquals(before, comicBookCollectionRepository.refreshCount)
    }

    @Test
    fun testSetTextSearchesLikeTheShelves() {
        // Given
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook),
        )

        // When: a clause in the shelves' query language (FIX-78)
        viewModel.setText("series IS Series 2")

        // Then
        assertEquals("series IS Series 2", viewModel.state.value.query.filter.text, "Kept in the filter, so the screen remembers it")
        assertEquals(listOf(E2), displayedIds())
        assertEquals(2, viewModel.state.value.totalInCollection, "The total counts the whole library, not just matches")
    }

    @Test
    fun testPlainWordsMatchAnywhere() {
        // Given
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook),
        )

        // When: no field named
        viewModel.setText(Fixtures.imageComicsComicBookPublisher.name)

        // Then: found by its publisher, which the old title/creator/event search didn't look at
        assertEquals(listOf(E2), displayedIds())
    }

    @Test
    fun testIncompleteClauseKeepsShowingEverything() {
        // Given
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook),
        )

        // When: a field with no operator or value yet
        viewModel.setText("series ")

        // Then: nothing to search on yet, as on the shelves
        assertEquals(listOf(E1, E2), displayedIds())
    }

    @Test
    fun testSearchSuggestsFieldsToStart() {
        // When
        viewModel.setText("")

        // Then
        assertTrue(SearchSuggestion("SERIES", "SERIES ") in viewModel.state.value.search.suggestions)
    }

    @Test
    fun testSuggestedValuesComeFromTheComicsInView() {
        // Given: browsing C1, which holds only the DC comic
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook, containerId = C1),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook, containerId = C2),
        )
        viewModel.toggleContainer(C1)

        // When
        viewModel.setText("series IS ")

        // Then: only this container's series are offered
        assertEquals(listOf(SearchSuggestion("Series 1", "series IS Series 1 ")), viewModel.state.value.search.suggestions)
    }

    @Test
    fun testToggleSeriesAddsThenRemovesFilter() {
        // Given
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook),
        )

        // When / Then: first tap narrows to that series
        viewModel.toggleSeries(dcComicBook.series.id)
        assertEquals(setOf(dcComicBook.series.id), viewModel.state.value.query.filter.seriesIds)
        assertEquals(listOf(E1), displayedIds())

        // When / Then: second tap clears it
        viewModel.toggleSeries(dcComicBook.series.id)
        assertTrue(viewModel.state.value.query.filter.seriesIds.isEmpty())
        assertEquals(listOf(E1, E2), displayedIds())
    }

    @Test
    fun testTogglePublisherFiltersEntries() {
        // Given
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook),
            Fixtures.comicBookCollectionEntry(E3, dynamiteComicBook),
        )

        // When: OR within one dimension
        viewModel.togglePublisher(Fixtures.dcComicBookPublisher.id)
        viewModel.togglePublisher(Fixtures.dynamiteEntertainmentComicBookPublisher.id)

        // Then
        assertEquals(listOf(E1, E3), displayedIds())
    }

    @Test
    fun testToggleCharacterShowsTheComicsTheyreIn() {
        // Given (FEAT-49)
        val batman = CharacterRef(CharacterId(1), "Batman")
        val robin = CharacterRef(CharacterId(2), "Robin")
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook.copy(characters = listOf(batman, robin))),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook.copy(characters = emptyList())),
            Fixtures.comicBookCollectionEntry(E3, dynamiteComicBook.copy(characters = listOf(robin))),
        )

        // When
        viewModel.toggleCharacter(batman.id)

        // Then: and the facet lists both, most used first
        assertEquals(listOf(E1), displayedIds())
        assertEquals(listOf("Robin", "Batman"), viewModel.state.value.facets.characters.map { it.label })

        // When: toggled off again
        viewModel.toggleCharacter(batman.id)

        // Then
        assertEquals(listOf(E1, E2, E3), displayedIds())
    }

    @Test
    fun testToggleContainerShowsOnlyThatContainer() {
        // Given
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook, containerId = C1),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook, containerId = C2),
            Fixtures.comicBookCollectionEntry(E3, dynamiteComicBook),
        )

        // When
        viewModel.toggleContainer(C1)

        // Then
        assertEquals(setOf(C1), viewModel.state.value.query.filter.containerIds)
        assertEquals(listOf(E1), displayedIds())
    }

    @Test
    fun testCreatorAndStoryArcTogglesUpdateTheirOwnFilterDimension() {
        // When
        viewModel.toggleWriter(ComicBookCreatorId(10))
        viewModel.toggleArtist(ComicBookCreatorId(20))
        viewModel.toggleStoryArc(StoryArcKey.Catalog(StoryArcId(30)))

        // Then: each toggle lands in its own dimension and nowhere else
        val filter = viewModel.state.value.query.filter
        assertEquals(setOf(ComicBookCreatorId(10)), filter.writerIds)
        assertEquals(setOf(ComicBookCreatorId(20)), filter.artistIds)
        assertEquals(setOf<StoryArcKey>(StoryArcKey.Catalog(StoryArcId(30))), filter.storyArcs)
        assertTrue(filter.seriesIds.isEmpty() && filter.publisherIds.isEmpty() && filter.containerIds.isEmpty())
    }

    @Test
    fun testClearFiltersResetsFilterButKeepsSortAndSearch() {
        // Given
        viewModel.setSort(ComicBookCollectionSort.RECENTLY_ADDED)
        viewModel.setText("Batman")
        viewModel.toggleSeries(ComicBookSeriesId(1))

        // When: "Clear all" in the filter menu
        viewModel.clearFilters()

        // Then: the search bar keeps its text, which it clears with its own button
        assertEquals(ComicBookCollectionQueryFilter(text = "Batman"), viewModel.state.value.query.filter)
        assertEquals(
            ComicBookCollectionSort.RECENTLY_ADDED,
            viewModel.state.value.query.sort,
            "Clearing filters must not throw away the user's chosen sort",
        )
    }

    @Test
    fun testShowOnlyReplacesWholeFilter() {
        // Given: an unrelated search is active
        viewModel.setText("Batman")

        // When: deep-linking from a creator page ("everything by this writer in my library")
        val writerOnly = ComicBookCollectionQueryFilter(writerIds = setOf(ComicBookCreatorId(10)))
        viewModel.showOnly(writerOnly)

        // Then
        assertEquals(writerOnly, viewModel.state.value.query.filter)
    }

    @Test
    fun testCurrentFilterIsTheFilterShowingNow() {
        // Given
        val writerOnly = ComicBookCollectionQueryFilter(writerIds = setOf(ComicBookCreatorId(10)))
        viewModel.showOnly(writerOnly)

        // When: a search is typed on top
        viewModel.setText("Saga")

        // Then: read straight away, as a library screen being left does (FIX-74)
        assertEquals(writerOnly.copy(text = "Saga"), viewModel.currentFilter)
    }

    @Test
    fun testSetSortReordersEntries() {
        // Given
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook, addedAtEpochMillis = 1),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook, addedAtEpochMillis = 2),
            Fixtures.comicBookCollectionEntry(E3, dynamiteComicBook, addedAtEpochMillis = 3),
        )
        assertEquals(listOf(E1, E2, E3), displayedIds()) // default: series then issue

        // When
        viewModel.setSort(ComicBookCollectionSort.RECENTLY_ADDED)

        // Then
        assertEquals(listOf(E3, E2, E1), displayedIds())
    }

    @Test
    fun testApplyUserSortOverridesQuerySortUntilCleared() {
        // Given
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook),
            Fixtures.comicBookCollectionEntry(E3, dynamiteComicBook),
        )
        val titleDescending = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE, ascending = false)))

        // When
        viewModel.applyUserSort(titleDescending)

        // Then
        assertEquals(titleDescending, viewModel.state.value.userSortSpec)
        assertEquals(listOf(E3, E2, E1), displayedIds())

        // When: cleared
        viewModel.applyUserSort(null)

        // Then: back to the query's sort
        assertNull(viewModel.state.value.userSortSpec)
        assertEquals(listOf(E1, E2, E3), displayedIds())
    }

    @Test
    fun testSortsAndSearchesByTheUsersArcAliases() {
        // Given: Absolute Power files before Knightfall by name, but the user calls it "Zeta" (FEAT-46)
        val absolutePower = StoryArcRef(StoryArcId(1), "Absolute Power")
        val knightfall = StoryArcRef(StoryArcId(2), "Knightfall")
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook.copy(storyArcs = listOf(absolutePower))),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook.copy(storyArcs = listOf(knightfall))),
        )
        val aliases = MutableStateFlow(StoryArcAliases.NONE)
        val withAliases = ComicBookCollectionViewModel(
            viewComicBookCollectionUseCase = ViewComicBookCollectionUseCase(comicBookCollectionRepository),
            refreshComicBookCollectionUseCase = RefreshComicBookCollectionUseCase(comicBookCollectionRepository),
            removeComicBookFromCollectionUseCase = RemoveComicBookFromCollectionUseCase(comicBookCollectionRepository),
            syncRepository = syncRepository,
            arcAliases = aliases,
        )
        withAliases.applyUserSort(ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.EVENT_ALIAS))))
        val shown = { withAliases.state.value.comicBookCollectionEntries.map { it.id } }

        // Then: no aliases yet, so by the arcs' own names
        assertEquals(listOf(E1, E2), shown())

        // When
        aliases.value = StoryArcAliases.of(listOf(UserStoryArc(UserStoryArcId("ap"), "Absolute Power", catalogId = absolutePower.id, alias = "Zeta")))

        // Then
        assertEquals(listOf(E2, E1), shown())

        // When
        withAliases.setText("arc is zeta")

        // Then
        assertEquals(listOf(E1), shown())
    }

    @Test
    fun testTimelineFollowsTheUsersTopSortLevel() {
        // Given
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook),
        )

        // Then: nothing of the user's, so Show All Comics' own order, series by letter (FEAT-43)
        assertEquals(ComicBookCollectionSortField.TITLE, viewModel.state.value.timeline?.field)
        assertEquals(listOf("S", "S"), viewModel.state.value.timeline?.labels)

        // When
        viewModel.applyUserSort(ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER))))

        // Then: one label per comic, in the order they show
        val timeline = viewModel.state.value.timeline
        assertEquals(ComicBookCollectionSortField.ISSUE_NUMBER, timeline?.field)
        assertEquals(listOf("1", "1"), timeline?.labels)

        // When
        viewModel.applyUserSort(null)

        // Then: back to the library's order
        assertEquals(ComicBookCollectionSortField.TITLE, viewModel.state.value.timeline?.field)
    }

    @Test
    fun testRemoveRemovesEntry() {
        // When
        viewModel.remove(E1)

        // Then
        assertEquals(listOf(E1), comicBookCollectionRepository.removed)
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun testRemoveFailureShowsMessage() {
        // Given
        comicBookCollectionRepository.removeError = ApplicationError.NotFound

        // When
        viewModel.remove(E1)

        // Then
        assertEquals(ApplicationError.NotFound.toUiMessage(), viewModel.state.value.message)
    }

    @Test
    fun testRemoveAllUnresolvedRemovesOnlyEntriesWithoutComicBook() {
        // Given: one resolved comic, one failed lookup, one still pending
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook),
            Fixtures.comicBookCollectionEntry(E2, state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED),
            Fixtures.comicBookCollectionEntry(E3, state = ComicBookCollectionEntryLifecycleState.PENDING),
        )

        // When
        viewModel.removeAllUnresolved()

        // Then
        assertEquals(setOf(E2, E3), comicBookCollectionRepository.removed.toSet())
    }

    @Test
    fun testMoveToContainerRefreshesCollection() {
        // Given
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.moveToContainer(E1, C1)

        // Then
        assertEquals(listOf(E1 to C1), containerRepository.moves)
        assertEquals(1, containerRepository.refreshContainersCount, "Container entry counts must update after a move")
        assertTrue(
            comicBookCollectionRepository.refreshCount > before,
            "Collection must be refreshed after moveToContainer so the UI updates without a restart",
        )
    }

    @Test
    fun testMoveToContainerFailureShowsMessageAndSkipsRefresh() {
        // Given
        containerRepository.failingMoves = setOf(E1)
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.moveToContainer(E1, C1)

        // Then
        assertEquals(ApplicationError.Unexpected("move failed").toUiMessage(), viewModel.state.value.message)
        assertEquals(0, containerRepository.refreshContainersCount)
        assertEquals(before, comicBookCollectionRepository.refreshCount)
    }

    @Test
    fun testMoveToContainerWithoutContainerRepositoryOnlyRefreshesCollection() {
        // Given: a build with no container support
        val viewModel = newViewModel(containerRepository = null)
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.moveToContainer(E1, C1)

        // Then: no crash, no error, and the collection still re-syncs
        assertNull(viewModel.state.value.message)
        assertEquals(before + 1, comicBookCollectionRepository.refreshCount)
    }

    @Test
    fun testCreateContainerAndMoveMovesIntoNewContainer() {
        // Given
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.createContainerAndMove("Long Box 1", ContainerKind.LONG_BOX, E1)

        // Then
        assertEquals(listOf("Long Box 1" to ContainerKind.LONG_BOX), containerRepository.createdContainers)
        assertEquals(listOf(E1 to MockContainerRepository.NEW_CONTAINER_ID), containerRepository.moves)
        assertEquals(1, containerRepository.refreshContainersCount)
        assertTrue(comicBookCollectionRepository.refreshCount > before)
    }

    @Test
    fun testCreateContainerFailureShowsMessageAndSkipsMove() {
        // Given
        containerRepository.createContainerError = ApplicationError.Offline

        // When
        viewModel.createContainerAndMove("Long Box 1", ContainerKind.LONG_BOX, E1)

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), viewModel.state.value.message)
        assertTrue(containerRepository.moves.isEmpty(), "Nothing to move into if the container was never created")
    }

    @Test
    fun testCreateContainerAndMoveShowsMessageWhenMoveFails() {
        // Given: the container is created but the move is rejected
        containerRepository.failingMoves = setOf(E1)

        // When
        viewModel.createContainerAndMove("Long Box 1", ContainerKind.LONG_BOX, E1)

        // Then
        assertEquals(ApplicationError.Unexpected("move failed").toUiMessage(), viewModel.state.value.message)
        assertEquals(0, containerRepository.refreshContainersCount)
    }

    @Test
    fun testCreateContainerAndMoveIsNoOpWithoutContainerRepository() {
        // Given
        val viewModel = newViewModel(containerRepository = null)
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.createContainerAndMove("Long Box 1", ContainerKind.LONG_BOX, E1)

        // Then
        assertNull(viewModel.state.value.message)
        assertEquals(before, comicBookCollectionRepository.refreshCount)
    }

    @Test
    fun testRemoveFromContainerRefreshesCollection() {
        // Given
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.removeFromContainer(E1)

        // Then
        assertEquals(listOf(E1), containerRepository.removedFromContainer)
        assertEquals(1, containerRepository.refreshContainersCount)
        assertTrue(
            comicBookCollectionRepository.refreshCount > before,
            "Collection must be refreshed after removeFromContainer so the entry moves to unsorted view",
        )
    }

    @Test
    fun testRemoveFromContainerFailureShowsMessage() {
        // Given
        containerRepository.removeFromContainerError = ApplicationError.Offline

        // When
        viewModel.removeFromContainer(E1)

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), viewModel.state.value.message)
        assertEquals(0, containerRepository.refreshContainersCount)
    }

    private val titleZToA = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE, ascending = false)))

    private fun givenComicsInContainer(entrySort: ComicBookCollectionSortSpec = ComicBookCollectionSortSpec()) {
        containerRepository.containers.value = listOf(
            Container(C1, "Long Box 1", ContainerKind.LONG_BOX, entryCount = 3, createdAtEpochMillis = 0, entrySort = entrySort),
        )
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook, containerId = C1),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook, containerId = C1),
            Fixtures.comicBookCollectionEntry(E3, dynamiteComicBook, containerId = C1),
        )
    }

    @Test
    fun testSortingAContainerSavesItsOrderStraightAway() {
        // Given
        givenComicsInContainer()
        viewModel.toggleContainer(C1)

        // When
        viewModel.applyUserSort(titleZToA)

        // Then: saved for every device, with no separate save step
        assertEquals(listOf(C1 to titleZToA), containerRepository.entrySorts)
        assertEquals(titleZToA, viewModel.state.value.userSortSpec)
        assertEquals(listOf(E3, E2, E1), displayedIds())
    }

    @Test
    fun testAContainerOpensInItsSavedOrder() {
        // Given: ordered on another device
        givenComicsInContainer(entrySort = titleZToA)

        // When
        viewModel.toggleContainer(C1)

        // Then
        assertEquals(titleZToA, viewModel.state.value.userSortSpec)
        assertEquals(listOf(E3, E2, E1), displayedIds())
    }

    @Test
    fun testAContainersOrderDoesNotApplyToTheWholeLibrary() {
        // Given
        givenComicsInContainer(entrySort = titleZToA)

        // Then
        assertNull(viewModel.state.value.userSortSpec)
        assertEquals(listOf(E1, E2, E3), displayedIds())
    }

    @Test
    fun testClearingAContainersOrderSavesTheDefault() {
        // Given
        givenComicsInContainer(entrySort = titleZToA)
        viewModel.toggleContainer(C1)

        // When
        viewModel.applyUserSort(null)

        // Then
        assertEquals(listOf(C1 to ComicBookCollectionSortSpec()), containerRepository.entrySorts)
        assertNull(viewModel.state.value.userSortSpec)
        assertEquals(listOf(E1, E2, E3), displayedIds())
    }

    @Test
    fun testAnOrderThatCannotBeSavedGoesBackToTheSavedOne() {
        // Given
        givenComicsInContainer()
        viewModel.toggleContainer(C1)
        containerRepository.entrySortError = ApplicationError.Offline

        // When
        viewModel.applyUserSort(titleZToA)

        // Then
        assertEquals(ApplicationError.Offline.toUiMessage(), viewModel.state.value.message)
        assertNull(viewModel.state.value.userSortSpec)
        assertEquals(listOf(E1, E2, E3), displayedIds())
    }

    @Test
    fun testSortingTheWholeLibrarySavesItForEveryDevice() {
        // Given
        givenComicsInContainer()

        // When: not viewing one container (FIX-99)
        viewModel.applyUserSort(titleZToA)

        // Then: saved for the account, not to a container
        assertEquals(listOf(titleZToA), containerRepository.librarySorts)
        assertTrue(containerRepository.entrySorts.isEmpty())
        assertEquals(titleZToA, viewModel.state.value.userSortSpec)
        assertEquals(listOf(E3, E2, E1), displayedIds())
    }

    @Test
    fun testTheWholeLibraryOpensInTheAccountsOrder() {
        // Given: ordered on another device
        givenComicsInContainer()

        // When
        containerRepository.librarySort.value = titleZToA

        // Then
        assertEquals(titleZToA, viewModel.state.value.userSortSpec)
        assertEquals(listOf(E3, E2, E1), displayedIds())
    }

    @Test
    fun testTheLibrarysOrderDoesNotApplyToAContainer() {
        // Given
        givenComicsInContainer()
        containerRepository.librarySort.value = titleZToA

        // When
        viewModel.toggleContainer(C1)

        // Then: the box keeps its own (default) order
        assertNull(viewModel.state.value.userSortSpec)
        assertEquals(listOf(E1, E2, E3), displayedIds())
    }

    @Test
    fun testClearingTheLibrarysOrderSavesTheDefault() {
        // Given
        givenComicsInContainer()
        containerRepository.librarySort.value = titleZToA

        // When
        viewModel.applyUserSort(null)

        // Then
        assertEquals(listOf(ComicBookCollectionSortSpec()), containerRepository.librarySorts)
        assertNull(viewModel.state.value.userSortSpec)
        assertEquals(listOf(E1, E2, E3), displayedIds())
    }

    @Test
    fun testALibraryOrderThatCannotBeSavedSaysWhy() {
        // Given
        givenComicsInContainer()
        containerRepository.librarySortError = ApplicationError.Offline

        // When
        viewModel.applyUserSort(titleZToA)

        // Then: the order the account has stays
        assertEquals(ApplicationError.Offline.toUiMessage(), viewModel.state.value.message)
        assertNull(viewModel.state.value.userSortSpec)
        assertEquals(listOf(E1, E2, E3), displayedIds())
    }

    @Test
    fun testWithoutContainersTheOrderIsKeptForThisVisit() {
        // Given
        val viewModel = newViewModel(containerRepository = null)
        viewModel.toggleContainer(C1)

        // When
        viewModel.applyUserSort(titleZToA)

        // Then
        assertEquals(titleZToA, viewModel.state.value.userSortSpec)
    }

    @Test
    fun testEnterSelectionModeSelectsOnlyThatEntry() {
        // Given: a stale selection
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)

        // When: long-press a different comic
        viewModel.enterSelectionMode(E3)

        // Then
        assertEquals(listOf(E3), viewModel.state.value.selectedEntries)
        assertTrue(viewModel.state.value.isInSelectionMode)
    }

    @Test
    fun testToggleSelectionAddsAndRemoves() {
        // Given
        viewModel.enterSelectionMode(E1)

        // When / Then: tapping another comic adds it
        viewModel.toggleSelection(E2)
        assertEquals(listOf(E1, E2), viewModel.state.value.selectedEntries)

        // When / Then: tapping both again empties the selection and leaves selection mode
        viewModel.toggleSelection(E1)
        viewModel.toggleSelection(E2)
        assertTrue(viewModel.state.value.selectedEntries.isEmpty())
        assertFalse(viewModel.state.value.isInSelectionMode)
    }

    @Test
    fun testClearSelectionExitsSelectionMode() {
        // Given
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)

        // When
        viewModel.clearSelection()

        // Then
        assertFalse(viewModel.state.value.isInSelectionMode)
    }

    @Test
    fun testDeselectLetsGoOfTheComicsAnActionFinishedWith() {
        // Given: an arc saved to E1 and E2, finishing after E3 was picked as well (FIX-94)
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)
        viewModel.toggleSelection(E3)

        // When
        viewModel.deselect(listOf(E1, E2))

        // Then: E3 wasn't part of the finished action, so it stays picked
        assertEquals(listOf(E3), viewModel.state.value.selectedEntries)
        assertTrue(viewModel.state.value.isInSelectionMode)
    }

    @Test
    fun testDeselectingTheWholeSelectionExitsSelectionMode() {
        // Given
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)

        // When: the action ran on everything picked
        viewModel.deselect(setOf(E2, E1))

        // Then
        assertTrue(viewModel.state.value.selectedEntries.isEmpty())
        assertFalse(viewModel.state.value.isInSelectionMode)
    }

    @Test
    fun testDeselectAfterTheSelectionWasDroppedChangesNothing() {
        // Given: a new selection, made after the comics an action ran on were let go
        viewModel.enterSelectionMode(E3)

        // When: the finished action's comics aren't picked any more
        viewModel.deselect(listOf(E1, E2))

        // Then
        assertEquals(listOf(E3), viewModel.state.value.selectedEntries)
    }

    @Test
    fun testMoveSelectedToRefreshesCollection() {
        // Given
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.moveSelectedTo(C1)

        // Then
        assertEquals(setOf(E1 to C1, E2 to C1), containerRepository.moves.toSet())
        assertTrue(viewModel.state.value.selectedEntries.isEmpty())
        assertEquals(1, containerRepository.refreshContainersCount, "Containers refresh once, not once per comic")
        assertTrue(
            comicBookCollectionRepository.refreshCount > before,
            "Collection must be refreshed after moveSelectedTo so moved comics leave the source container",
        )
    }

    @Test
    fun testMoveSelectedToMarksEntriesPendingUntilMovesComplete() {
        // Given: a slow server
        val gate = CompletableDeferred<Unit>()
        containerRepository.moveGate = gate
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)

        // When
        viewModel.moveSelectedTo(C1)

        // Then: selection clears immediately and both comics show as in flight (grayed out)
        assertTrue(viewModel.state.value.selectedEntries.isEmpty())
        assertEquals(setOf(E1, E2), viewModel.state.value.pendingMoveEntries)

        // When: the server answers
        gate.complete(Unit)
        mainDispatcher.scheduler.runCurrent()

        // Then
        assertTrue(viewModel.state.value.pendingMoveEntries.isEmpty())
    }

    @Test
    fun testMoveSelectedToPartialFailureShowsMessageAndStillRefreshes() {
        // Given: one of the two moves is rejected
        containerRepository.failingMoves = setOf(E2)
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.moveSelectedTo(C1)

        // Then: the user is told, nothing stays grayed out, and the successful move still shows up
        assertEquals(UiMessage("Failed to move some comics"), viewModel.state.value.message)
        assertTrue(viewModel.state.value.pendingMoveEntries.isEmpty())
        assertEquals(1, containerRepository.refreshContainersCount)
        assertTrue(comicBookCollectionRepository.refreshCount > before)
    }

    @Test
    fun testMoveSelectedToWithEmptySelectionDoesNothing() {
        // Given
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.moveSelectedTo(C1)

        // Then
        assertTrue(containerRepository.moves.isEmpty())
        assertEquals(0, containerRepository.refreshContainersCount)
        assertEquals(before, comicBookCollectionRepository.refreshCount)
    }

    @Test
    fun testMoveToContainerIntoAFullBoxIsRefused() {
        // Given
        givenC1IsAShortBoxHolding(150)
        val before = comicBookCollectionRepository.refreshCount

        // When
        viewModel.moveToContainer(E1, C1)

        // Then
        assertTrue(containerRepository.moves.isEmpty())
        assertEquals(UiMessage("Short Box 1 is full (150 comics). Pick another container."), viewModel.state.value.message)
        assertEquals(0, containerRepository.refreshContainersCount)
        assertEquals(before, comicBookCollectionRepository.refreshCount)
    }

    @Test
    fun testMoveToContainerIntoTheLastSlotMoves() {
        // Given
        givenC1IsAShortBoxHolding(149)

        // When
        viewModel.moveToContainer(E1, C1)

        // Then
        assertEquals(listOf(E1 to C1), containerRepository.moves)
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun testMoveSelectedToThatWouldOverfillMovesNothingAndKeepsTheSelection() {
        // Given: room for one, two selected
        givenC1IsAShortBoxHolding(149)
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)

        // When
        viewModel.moveSelectedTo(C1)

        // Then: nothing moves, and the selection stays so another box can be picked
        assertTrue(containerRepository.moves.isEmpty())
        assertEquals(UiMessage("Short Box 1 only has room for 1 more comic, not 2."), viewModel.state.value.message)
        assertEquals(listOf(E1, E2), viewModel.state.value.selectedEntries)
        assertTrue(viewModel.state.value.pendingMoveEntries.isEmpty())
        assertEquals(0, containerRepository.refreshContainersCount)
    }

    @Test
    fun testMoveSelectedToThatFillsTheBoxMovesThemAll() {
        // Given: room for exactly two
        givenC1IsAShortBoxHolding(148)
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)

        // When
        viewModel.moveSelectedTo(C1)

        // Then
        assertEquals(setOf(E1 to C1, E2 to C1), containerRepository.moves.toSet())
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun testMoveSelectedToShowsTheServersReasonWhenItRefuses() {
        // Given: the box filled up on another device, so the server refuses one move
        containerRepository.failingMoves = setOf(E2)
        containerRepository.failingMoveError = ApplicationError.InvalidInput("Short Box 1 is full.")
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)

        // When
        viewModel.moveSelectedTo(C1)

        // Then
        assertEquals(UiMessage("Short Box 1 is full."), viewModel.state.value.message)
    }

    /** A view model that handles dividers (FEAT-47), browsing short box [C1] holding E1 and E2, with [dividers]. */
    private fun browsingABoxWith(vararg dividers: ComicBookDivider): ComicBookCollectionViewModel {
        containerRepository.containers.value = listOf(
            Fixtures.container(C1.value, kind = ContainerKind.SHORT_BOX, name = "Event Box", entryCount = 2).copy(dividers = dividers.toList()),
        )
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, dcComicBook, containerId = C1),
            Fixtures.comicBookCollectionEntry(E2, imageComicBook, containerId = C1),
        )
        val checkRoom = CheckContainerRoomUseCase(comicBookCollectionRepository, containerRepository)
        return ComicBookCollectionViewModel(
            viewComicBookCollectionUseCase = ViewComicBookCollectionUseCase(comicBookCollectionRepository),
            refreshComicBookCollectionUseCase = RefreshComicBookCollectionUseCase(comicBookCollectionRepository),
            removeComicBookFromCollectionUseCase = RemoveComicBookFromCollectionUseCase(comicBookCollectionRepository),
            syncRepository = syncRepository,
            containerRepository = containerRepository,
            checkContainerRoomUseCase = checkRoom,
            saveComicBookDividerUseCase = SaveComicBookDividerUseCase(containerRepository, checkRoom),
        ).also { it.toggleContainer(C1) }
    }

    private fun divider(
        id: String,
        position: Int,
    ) = ComicBookDivider(ComicBookDividerId(id), id.uppercase(), ComicBookDividerColor.BLUE, position)

    /** The box view front to back: entry ids for comics, titles for dividers. */
    private fun ComicBookCollectionViewModel.boxShown() = state.value.boxItems.map {
        when (it) {
            is BoxItem.Comic -> it.entry.id.value
            is BoxItem.Divider -> it.divider.title
        }
    }

    @Test
    fun testTheWholeBoxShowsItsDividersAmongItsComics() {
        // Given (FEAT-47)
        val box = browsingABoxWith(divider("a", 1))

        // Then
        assertEquals(C1, box.state.value.box?.id)
        assertEquals(listOf("e1", "A", "e2"), box.boxShown())
    }

    @Test
    fun testASearchHidesTheDividers() {
        // Given: positions count the whole box, so they can't stand among some of it
        val box = browsingABoxWith(divider("a", 1))

        // When
        box.setText("series IS Series 2")

        // Then
        assertNull(box.state.value.box)
        assertEquals(listOf("e2"), box.boxShown())
    }

    @Test
    fun testTheLibraryAndStacksShowNoDividers() {
        // Given
        val box = browsingABoxWith(divider("a", 1))

        // When: back to the whole library
        box.toggleContainer(C1)

        // Then
        assertNull(box.state.value.box)
        assertEquals(listOf("e1", "e2"), box.boxShown())

        // When: the box is a stack
        containerRepository.containers.value = containerRepository.containers.value.map { it.copy(kind = ContainerKind.STACK) }
        box.toggleContainer(C1)

        // Then
        assertNull(box.state.value.box)
    }

    @Test
    fun testAddingADividerPutsItInFrontOfThePageShowing() {
        // Given
        val box = browsingABoxWith()

        // When
        box.addDivider(ComicBookDividerDraft(" 1.1 Owls ", ComicBookDividerColor.PINK), position = 1)

        // Then
        assertEquals(listOf(Triple(C1, ComicBookDividerDraft("1.1 Owls", ComicBookDividerColor.PINK), 1)), containerRepository.addedDividers)
        assertEquals(listOf("e1", "1.1 Owls", "e2"), box.boxShown())
    }

    @Test
    fun testAFullBoxRefusesADividerWithAReason() {
        // Given: 150 comics in the box
        val box = browsingABoxWith()
        comicBookCollectionRepository.entries.value = Fixtures.entriesIn(C1, 150)

        // When
        box.addDivider(ComicBookDividerDraft(), position = 0)

        // Then
        assertEquals(UiMessage("Event Box is full, so there's no room for a divider."), box.state.value.message)
        assertTrue(containerRepository.addedDividers.isEmpty())
    }

    @Test
    fun testADroppedDividerShowsInItsNewPlaceWhileItSaves() {
        // Given: the save is held
        val box = browsingABoxWith(divider("a", 0))
        val gate = CompletableDeferred<Unit>()
        containerRepository.dividerMoveGate = gate

        // When
        box.moveDivider(ComicBookDividerId("a"), 2)

        // Then: there at once, and still there once saved
        assertEquals(listOf("e1", "e2", "A"), box.boxShown())
        gate.complete(Unit)
        assertEquals(listOf(ComicBookDividerId("a") to 2), containerRepository.movedDividers)
        assertEquals(listOf("e1", "e2", "A"), box.boxShown())
    }

    @Test
    fun testADividerThatCantBeMovedGoesBack() {
        // Given
        val box = browsingABoxWith(divider("a", 0))
        containerRepository.dividerError = ApplicationError.Offline

        // When
        box.moveDivider(ComicBookDividerId("a"), 2)

        // Then
        assertEquals(listOf("A", "e1", "e2"), box.boxShown())
        assertEquals(ApplicationError.Offline.toUiMessage(), box.state.value.message)
    }

    @Test
    fun testADividerIsChangedAndTakenOut() {
        // Given
        val box = browsingABoxWith(divider("a", 1))

        // When
        box.editDivider(ComicBookDividerId("a"), ComicBookDividerDraft("1.2 Joker", ComicBookDividerColor.GREEN))

        // Then
        assertEquals(listOf("e1", "1.2 Joker", "e2"), box.boxShown())

        // When
        box.removeDivider(ComicBookDividerId("a"))

        // Then
        assertEquals(listOf(ComicBookDividerId("a")), containerRepository.removedDividers)
        assertEquals(listOf("e1", "e2"), box.boxShown())
    }

    @Test
    fun testWithoutDividersNothingHappens() {
        // Given: the library view model as built without dividers
        viewModel.toggleContainer(C1)

        // When
        viewModel.addDivider(ComicBookDividerDraft(), position = 0)
        viewModel.moveDivider(ComicBookDividerId("a"), 1)

        // Then
        assertNull(viewModel.state.value.box)
        assertTrue(containerRepository.addedDividers.isEmpty())
        assertTrue(containerRepository.movedDividers.isEmpty())
    }

    private companion object {
        /** Mirrors ComicBookCollectionViewModel.POLL_INTERVAL_MS. */
        const val POLL_INTERVAL_MS = 5_000L

        val E1 = ComicBookCollectionEntryId("e1")
        val E2 = ComicBookCollectionEntryId("e2")
        val E3 = ComicBookCollectionEntryId("e3")
        val C1 = ContainerId("c1")
        val C2 = ContainerId("c2")
    }

    @Test
    fun testMovingASelectionIsOneTaskAndStoppedPartWayLeavesTheRestAlone() {
        // Given (FEAT-52)
        containerRepository.containers.value = listOf(Fixtures.container(C1.value, name = "Long Box 1"))
        taskRunner.stopAfter = 1
        viewModel.enterSelectionMode(E1)
        viewModel.toggleSelection(E2)

        // When
        viewModel.moveSelectedTo(C1)

        // Then: nothing stays grayed out, and stopping it is no failure
        assertEquals(listOf(Triple(AsyncTaskKind.MOVE_COMICS, "Long Box 1", 2)), taskRunner.runs.toList())
        assertEquals(listOf(E1 to C1), containerRepository.moves)
        assertTrue(viewModel.state.value.pendingMoveEntries.isEmpty())
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun testTheSyncBannerTellsPausedFromSyncing() {
        // Given (FEAT-52)
        val home = SyncState(isServerReachable = true, pendingChanges = 3, lastSyncedAtEpochMillis = 0)
        val banners = listOf(
            home.copy(pausedChanges = 1) to "Syncing 2 change(s)…",
            home.copy(pausedChanges = 3) to "3 change(s) paused",
            home.copy(isPaused = true) to "Syncing is paused · 3 change(s) queued",
            home.copy(pendingChanges = 0, isPaused = true, isServerReachable = false) to "Syncing is paused",
        )

        for ((sync, banner) in banners) {
            // When
            syncRepository.state.value = sync

            // Then
            assertEquals(banner, viewModel.state.value.syncBanner)
        }
    }

    @Test
    fun testAPausedLookupIsNeitherProcessingNorPolledFor() {
        // Given (FEAT-52)
        comicBookCollectionRepository.entries.value = listOf(
            Fixtures.comicBookCollectionEntry(E1, state = ComicBookCollectionEntryLifecycleState.PENDING).copy(isLookupPaused = true),
        )
        val before = comicBookCollectionRepository.refreshCount

        // When
        advancePastPollInterval()

        // Then
        assertEquals(0, viewModel.state.value.pendingCount)
        assertEquals(before, comicBookCollectionRepository.refreshCount)
    }
}
