package com.guturner.longbox.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.collecting.usecases.RefreshComicBookCollectionUseCase
import com.guturner.longbox.domain.collecting.usecases.RemoveComicBookFromCollectionUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.BoxContents
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.sorting.usecases.CheckContainerRoomUseCase
import com.guturner.longbox.domain.sorting.usecases.MoveComicBooksToContainerUseCase
import com.guturner.longbox.domain.sorting.usecases.SaveComicBookDividerUseCase
import com.guturner.longbox.domain.sorting.usecases.ViewComicBookCollectionUseCase
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRunnerRepository
import com.guturner.longbox.presentation.collecting.views.ComicBookCollectionViewModel
import com.guturner.longbox.testing.ContainerRepositoryContract
import com.guturner.longbox.ui.navigation.NavigationActions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** A phone or desktop with no camera unless it's given one. */
internal class FakePlatform(
    override val scanner: ScannerContent? = null,
    override val isCompactLayout: Boolean = false,
) : PlatformServices {
    override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = null
}

/**
 * The user's comics and the containers they're in, in memory, behaving as the synced ones do: a comic is in one
 * container at most, and a container counts what's in it. It's held to [ContainerRepositoryContract], as the real one is.
 * Set [failure] to have every change refused with it.
 */
internal class FakeLibrary(
    comics: List<ComicBookCollectionEntry> = emptyList(),
    containers: List<Container> = emptyList(),
) : ComicBookCollectionRepository,
    ContainerRepository,
    ComicBookScanRepository,
    AsyncTaskRunnerRepository {

    val comics = MutableStateFlow(comics)
    val containers = MutableStateFlow(containers)
    val librarySort = MutableStateFlow(ComicBookCollectionSortSpec())
    private val slots = MutableStateFlow(containers.map<Container, String?> { it.id.value })
    private var dividersAdded = 0
    var failure: ApplicationError? = null

    val sync = FakeSync()

    class FakeSync : SyncRepository {
        override val state = MutableStateFlow(SyncState(isServerReachable = true, pendingChanges = 0, lastSyncedAtEpochMillis = 0))

        override suspend fun syncNow(): Result<Unit> = Result.Success(Unit)
    }

    fun container(name: String): Container = containers.value.single { it.name == name }

    fun containerOf(id: ComicBookCollectionEntryId): String? = comics.value.single { it.id == id }.containerName

    /** The library screen's view model, wired as the app wires it. */
    fun viewModel() = CheckContainerRoomUseCase(this, this).let { room ->
        ComicBookCollectionViewModel(
            ViewComicBookCollectionUseCase(this),
            RefreshComicBookCollectionUseCase(this),
            RemoveComicBookFromCollectionUseCase(this),
            sync,
            this,
            room,
            saveComicBookDividerUseCase = SaveComicBookDividerUseCase(this, room),
            moveComicBooksToContainerUseCase = MoveComicBooksToContainerUseCase(this, this),
        )
    }

    private fun <T> unlessFailing(change: () -> T): Result<T> = failure?.let { Result.Failure(it) } ?: Result.Success(change())

    private fun change(
        id: ContainerId,
        change: (Container) -> Container,
    ): Result<Container> = failure?.let { Result.Failure(it) } ?: containers.value.firstOrNull { it.id == id }?.let(change)?.let { changed ->
        containers.update { all -> all.map { if (it.id == id) changed else it } }
        Result.Success(changed)
    } ?: Result.Failure(ApplicationError.NotFound)

    /** Each divider in a place of its own and none past the end, as the server keeps them. */
    private fun Container.fitting(
        dividers: List<ComicBookDivider>,
        placed: ComicBookDividerId,
    ): Container = copy(dividers = BoxContents.fit(dividers, comicCount = maxOf(entryCount, comics.value.count { it.containerId == id }), placed = placed))

    override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = comics

    override suspend fun refreshComicBookCollection(): Result<Unit> = Result.Success(Unit)

    override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> = unlessFailing {
        comics.update { all -> all.filterNot { it.id == id } }
    }

    override suspend fun queueComicBookScan(
        barcode: ComicBookBarcode,
        targetContainerId: ContainerId?,
    ): Result<ComicBookCollectionEntry> = unlessFailing {
        val entry = ComicBookCollectionEntry(
            ComicBookCollectionEntryId("scan-${comics.value.size}"),
            barcode.fullBarcode,
            ComicBookCollectionEntryLifecycleState.PENDING,
            comicBook = null,
            ownedCoverName = null,
            addedAtEpochMillis = 0,
        )
        comics.update { it + entry }
        targetContainerId?.let { file(entry.id, it) } ?: entry
    }

    override suspend fun <T, R> runEach(
        kind: AsyncTaskKind,
        subject: String?,
        items: Collection<T>,
        step: suspend (T) -> Result<R>,
    ): Map<T, Result<R>> = items.associateWith { step(it) }

    override fun observeContainers(): Flow<List<Container>> = containers

    override suspend fun refreshContainers(): Result<Unit> = Result.Success(Unit)

    override suspend fun createContainer(
        name: String,
        kind: ContainerKind,
        clientMutationId: String?,
    ): Result<Container> = unlessFailing {
        val made = Container(ContainerId("made-${containers.value.size}"), name, kind, entryCount = 0, createdAtEpochMillis = 1_000L + containers.value.size)
        containers.update { it + made }
        slots.update { it + made.id.value }
        made
    }

    override suspend fun renameContainer(
        id: ContainerId,
        newName: String,
    ): Result<Container> = change(id) { it.copy(name = newName) }

    override suspend fun updateContainerLabel(
        id: ContainerId,
        label: ContainerLabel?,
    ): Result<Container> = change(id) { it.copy(label = label) }

    override suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit> = unlessFailing {
        containers.update { all ->
            all.map { container ->
                orderedIds.indexOf(container.id).let {
                    if (it <
                        0
                    ) {
                        container
                    } else {
                        container.copy(sortOrder = it + 1)
                    }
                }
            }.sortedBy { it.sortOrder }
        }
    }

    override suspend fun updateContainerEntrySort(
        id: ContainerId,
        sort: ComicBookCollectionSortSpec,
    ): Result<Container> = change(id) { it.copy(entrySort = sort) }

    override suspend fun deleteContainer(id: ContainerId): Result<Unit> {
        if (containers.value.none { it.id == id }) return Result.Failure(ApplicationError.NotFound)
        return unlessFailing {
            containers.update { all -> all.filterNot { it.id == id } }
            comics.update { all ->
                all.map {
                    if (it.containerId ==
                        id
                    ) {
                        it.copy(state = ComicBookCollectionEntryLifecycleState.IN_STACK, containerId = null, containerName = null)
                    } else {
                        it
                    }
                }
            }
        }
    }

    override fun observeLibrarySort(): Flow<ComicBookCollectionSortSpec> = librarySort

    override suspend fun updateLibrarySort(sort: ComicBookCollectionSortSpec): Result<Unit> = unlessFailing { librarySort.value = sort }

    override suspend fun addDivider(
        id: ContainerId,
        draft: ComicBookDividerDraft,
        position: Int,
    ): Result<Container> = change(id) { box ->
        val added = ComicBookDivider(ComicBookDividerId("divider-${dividersAdded++}"), draft.title, draft.color, position)
        box.fitting(box.dividers + added, placed = added.id)
    }

    override suspend fun updateDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        draft: ComicBookDividerDraft,
    ): Result<Container> = change(id) { box ->
        box.copy(dividers = box.dividers.map { if (it.id == dividerId) it.copy(title = draft.title, color = draft.color) else it })
    }

    override suspend fun moveDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        position: Int,
    ): Result<Container> = change(id) { box ->
        box.fitting(box.dividers.map { if (it.id == dividerId) it.copy(position = position) else it }, placed = dividerId)
    }

    override suspend fun removeDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
    ): Result<Container> = change(id) { box -> box.copy(dividers = box.dividers.filterNot { it.id == dividerId }) }

    override suspend fun moveComicBookCollectionEntryToContainer(
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ): Result<ComicBookCollectionEntry> = if (containers.value.none { it.id == containerId }) {
        Result.Failure(ApplicationError.NotFound)
    } else {
        unlessFailing { file(comicBookCollectionEntryId, containerId) }
    }

    override suspend fun removeComicBookCollectionEntryFromContainer(
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
    ): Result<ComicBookCollectionEntry> = unlessFailing { file(comicBookCollectionEntryId, null) }

    override fun observeContainerSlotMap(): Flow<List<String?>> = slots

    override suspend fun updateContainerSlotMap(map: List<String?>) {
        slots.value = map
    }

    /** Where each container stands, by name, with null for a gap. */
    fun shelf(): List<String?> = slots.value.map { id -> containers.value.firstOrNull { it.id.value == id }?.name }

    /** A comic is in the stack or in a box; a scan still being looked up stays pending wherever it is. */
    private fun filedState(
        comic: ComicBookCollectionEntry,
        containerId: ContainerId?,
    ): ComicBookCollectionEntryLifecycleState {
        val isBox = containers.value.any { it.id == containerId && it.kind != ContainerKind.STACK }
        return when {
            comic.state !in FILED -> comic.state
            isBox -> ComicBookCollectionEntryLifecycleState.IN_BOX
            else -> ComicBookCollectionEntryLifecycleState.IN_STACK
        }
    }

    private fun file(
        id: ComicBookCollectionEntryId,
        containerId: ContainerId?,
    ): ComicBookCollectionEntry {
        val from = comics.value.single { it.id == id }.containerId
        val name = containers.value.firstOrNull { it.id == containerId }?.name
        comics.update { all ->
            all.map {
                if (it.id ==
                    id
                ) {
                    it.copy(state = filedState(it, containerId), containerId = containerId, containerName = name)
                } else {
                    it
                }
            }
        }
        containers.update { all ->
            all.map { it.copy(entryCount = it.entryCount + (if (it.id == containerId) 1 else 0) - (if (it.id == from) 1 else 0)) }
        }
        return comics.value.single { it.id == id }
    }
}

private val FILED = setOf(ComicBookCollectionEntryLifecycleState.IN_STACK, ComicBookCollectionEntryLifecycleState.IN_BOX)

/** Metron, answering from what it's given; set [failure] to have it fail. */
internal class FakeCatalog(
    var issues: List<ComicBook> = emptyList(),
    private val creators: List<ComicBookCreator> = emptyList(),
    private val arcs: List<StoryArc> = emptyList(),
) : ComicBookCatalogRepository {
    var failure: ApplicationError? = null

    /** Publishers whose releases can't be had, while the rest can. */
    var failingPublishers: Set<String> = emptySet()

    private fun <T> find(found: () -> T?): Result<T> = failure?.let { Result.Failure(it) }
        ?: found()?.let { Result.Success(it) }
        ?: Result.Failure(ApplicationError.NotFound)

    override suspend fun findComicBookById(id: ComicBookId): Result<ComicBook> = find { issues.firstOrNull { it.id == id } }

    override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> = find { creators.firstOrNull { it.id == id } }

    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> = find { arcs.firstOrNull { it.id == id } }

    override suspend fun findComicBookReleasesInRange(
        from: CalendarDate,
        to: CalendarDate,
        publisherNames: Set<String>,
    ): Result<List<ComicBook>> = if (publisherNames.any { it in failingPublishers }) {
        Result.Failure(ApplicationError.Offline)
    } else {
        find { issues.filter { publisherNames.isEmpty() || it.publisher.name in publisherNames } }
    }
}

/** An issue as the catalog has it, with only what a test cares about filled in. */
internal fun issue(
    series: String,
    number: Int,
    publisher: String = "DC Comics",
    credits: List<ComicBookCreatorCredit> = emptyList(),
    imageUrl: String? = null,
) = ComicBook(
    id = ComicBookId((series + number).hashCode().toLong()),
    publisher = ComicBookPublisher(PublisherId(publisher.hashCode().toLong()), publisher),
    series = ComicBookSeries(ComicBookSeriesId(series.hashCode().toLong()), series, series, 1, 2024),
    issueNumber = ComicBookIssueNumber("$number"),
    title = null,
    coverDate = null,
    storeDate = null,
    summary = null,
    coverA = ComicBookCover("Cover A", imageUrl, null),
    variantCovers = emptyList(),
    credits = credits,
    storyArcs = emptyList(),
    upc = null,
)

/** A copy of [comicBook] in the user's collection, in [container] if there is one; no comic is a scan not looked up yet. */
internal fun copyOf(
    comicBook: ComicBook?,
    id: String = comicBook?.displayTitle ?: "scan",
    container: Container? = null,
    barcode: String = "75960609558200111",
    state: ComicBookCollectionEntryLifecycleState =
        if (comicBook == null) ComicBookCollectionEntryLifecycleState.PENDING else ComicBookCollectionEntryLifecycleState.IN_STACK,
) = ComicBookCollectionEntry(
    id = ComicBookCollectionEntryId(id),
    scannedBarcode = barcode,
    state = state,
    comicBook = comicBook,
    ownedCoverName = null,
    addedAtEpochMillis = 0,
    containerId = container?.id,
    containerName = container?.name,
)

internal fun containerNamed(
    name: String,
    kind: ContainerKind = ContainerKind.LONG_BOX,
    entryCount: Int = 0,
    dividers: List<ComicBookDivider> = emptyList(),
) = Container(ContainerId(name), name, kind, entryCount, createdAtEpochMillis = 0, dividers = dividers)

internal val NOWHERE = NavigationActions(onBack = {}, onGoHome = {}, onOpenSettings = {}, onOpenMenuItem = {})

/** Waits for the view models, which work on their own threads, to have [text] on screen. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.awaitText(
    text: String,
    substring: Boolean = false,
): SemanticsNodeInteraction {
    waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    return onAllNodesWithText(text, substring = substring)[0]
}

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.click(text: String) {
    awaitText(text).performClick()
}

/** Waits for [condition], such as a change having reached the library. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.await(condition: () -> Boolean) = waitUntil(timeoutMillis = 5_000, condition = condition)

/** Metron's search, finding whatever names contain the words typed; set [failure] to have it fail. */
internal class FakeCatalogSearch(private val arcs: List<StoryArcRef> = emptyList()) : ComicBookCatalogSearchRepository {
    var failure: ApplicationError? = null

    private fun <T> found(all: List<T>): Result<List<T>> = failure?.let { Result.Failure(it) } ?: Result.Success(all)

    override suspend fun searchPublishers(query: String): Result<List<ComicBookPublisher>> = found(emptyList())

    override suspend fun searchSeries(
        query: String,
        publisherId: PublisherId?,
    ): Result<List<ComicBookSeriesSummary>> = found(emptyList())

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> = found(arcs.filter { it.name.contains(query, ignoreCase = true) })

    override suspend fun searchIssues(
        seriesId: ComicBookSeriesId,
        issueNumber: String,
    ): Result<List<ComicBook>> = found(emptyList())

    override suspend fun searchIssuesByBarcode(barcode: String): Result<List<ComicBook>> = found(emptyList())
}

/** The user's list of arcs, and which copies each is on. */
internal class FakeArcs(arcs: List<UserStoryArc> = emptyList()) : UserStoryArcRepository {
    val arcs = MutableStateFlow(arcs)
    val attached = MutableStateFlow(emptyMap<UserStoryArcId, Set<ComicBookCollectionEntryId>>())
    private val sort = MutableStateFlow(UserStoryArcSort.DEFAULT)
    var failure: ApplicationError? = null

    private fun <T> unlessFailing(change: () -> T): Result<T> = failure?.let { Result.Failure(it) } ?: Result.Success(change())

    private fun UserStoryArcDraft.saved(id: UserStoryArcId) = UserStoryArc(id, name, description, imageUrl, color, catalogId, alias)

    override fun observeArcs(): Flow<List<UserStoryArc>> = arcs

    override suspend fun refreshArcs(): Result<Unit> = Result.Success(Unit)

    override suspend fun createArc(draft: UserStoryArcDraft): Result<UserStoryArc> = unlessFailing {
        draft.saved(UserStoryArcId("arc-${arcs.value.size}")).also { made -> arcs.update { it + made } }
    }

    override suspend fun updateArc(
        id: UserStoryArcId,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc> = unlessFailing {
        draft.saved(id).also { saved -> arcs.update { all -> all.map { if (it.id == id) saved else it } } }
    }

    override suspend fun deleteArc(id: UserStoryArcId): Result<Unit> = unlessFailing { arcs.update { all -> all.filterNot { it.id == id } } }

    override suspend fun attachArc(
        id: UserStoryArcId,
        entryIds: List<ComicBookCollectionEntryId>,
    ): Result<Unit> = unlessFailing { attached.update { it + (id to it[id].orEmpty() + entryIds) } }

    override suspend fun detachArc(
        id: UserStoryArcId,
        entryId: ComicBookCollectionEntryId,
    ): Result<Unit> = unlessFailing { attached.update { it + (id to it[id].orEmpty() - entryId) } }

    override fun observeSort(): Flow<UserStoryArcSort> = sort

    override suspend fun saveSort(sort: UserStoryArcSort): Result<Unit> = unlessFailing { this.sort.value = sort }
}

/** The user's pull list in memory, with what they've picked up or skipped this week. */
internal class FakePullList(entries: List<PullListEntry> = emptyList()) : PullListRepository {
    val entries = MutableStateFlow(entries)
    val pickedUp = MutableStateFlow(emptySet<ComicBookId>())
    val skipped = MutableStateFlow(emptySet<ComicBookId>())

    private fun MutableStateFlow<Set<ComicBookId>>.toggle(id: ComicBookId) = update { if (id in it) it - id else it + id }

    override fun observePullList(): Flow<List<PullListEntry>> = entries

    override suspend fun addToPullList(entry: PullListEntry) = entries.update { it + entry }

    override suspend fun removeFromPullList(entry: PullListEntry) = entries.update { it - entry }

    override suspend fun refreshPullList(): Result<Unit> = Result.Success(Unit)

    override suspend fun isComicBookOnPullList(comicBook: ComicBook): Boolean = entries.value.any { it.matches(comicBook) }

    override fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>> = pickedUp

    override suspend fun togglePickedUp(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) = pickedUp.toggle(comicBookId)

    override fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>> = skipped

    override suspend fun toggleSkipped(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) = skipped.toggle(comicBookId)
}
