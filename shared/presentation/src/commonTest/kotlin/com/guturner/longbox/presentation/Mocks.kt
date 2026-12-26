package com.guturner.longbox.presentation

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookAliasRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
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
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.matches
import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import com.guturner.longbox.domain.session.entities.SyncState
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.domain.session.repositories.SyncRepository
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import com.guturner.longbox.domain.tasking.constants.AsyncTaskKind
import com.guturner.longbox.domain.tasking.repositories.AsyncTaskRunnerRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/*
 * Shared test doubles for the presentation layer. Each one succeeds by default and records its
 * calls; set an *Error field to make the next call fail, and a gate to hold a call in flight
 * until the test completes it.
 */

/** Catalog lookups: comics, creators and story arcs by id, and releases by week. */
class MockComicBookCatalogRepository(var comicBooks: List<ComicBook> = emptyList()) : ComicBookCatalogRepository {
    /** Ids passed to [findComicBookById], in call order. */
    val lookups = mutableListOf<ComicBookId>()

    /** Applies to every by-id lookup (comic, creator, story arc). */
    var lookupError: ApplicationError? = null

    /** Errors for the next by-id lookups, one each, before [lookupError] applies. */
    val lookupErrors = ArrayDeque<ApplicationError>()

    /** Holds every by-id lookup (comic, creator, story arc) in flight. */
    var lookupGate: CompletableDeferred<Unit>? = null

    /** Creators and story arcs the catalog knows; other ids come back NotFound. */
    val creators = mutableListOf<ComicBookCreator>()
    val storyArcs = mutableListOf<StoryArc>()
    val creatorLookups = mutableListOf<ComicBookCreatorId>()
    val storyArcLookups = mutableListOf<StoryArcId>()

    /** Weeks passed to [findComicBookReleasesInRange], in call order. */
    val requestedWeeks = mutableListOf<ComicBookReleaseWeek>()

    /** Publisher sets passed to [findComicBookReleasesInRange], in the same order as [requestedWeeks]. */
    val requestedPublishers = mutableListOf<Set<String>>()

    /** Per-week releases; weeks without an entry get [comicBooks]. */
    val comicBooksByWeekStart = mutableMapOf<CalendarDate, List<ComicBook>>()
    val gatesByWeekStart = mutableMapOf<CalendarDate, CompletableDeferred<Unit>>()
    var releasesError: ApplicationError? = null

    /** Holds a single publisher's releases in flight, so a test can watch the others stream in first. */
    val gatesByPublisher = mutableMapOf<String, CompletableDeferred<Unit>>()

    /** Fails only the requests that ask for these publishers. */
    val releasesErrorsByPublisher = mutableMapOf<String, ApplicationError>()

    /**
     * Full catalog records by id, for comics whose record differs from their weekly release listing (Metron's
     * releases leave out UPCs). Ids without one fall back to [comicBooks].
     */
    val details = mutableMapOf<ComicBookId, ComicBook>()

    override suspend fun findComicBookById(id: ComicBookId): Result<ComicBook> {
        lookups += id
        return lookUp { details[id] ?: comicBooks.firstOrNull { it.id == id } }
    }
    override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> {
        creatorLookups += id
        return lookUp { creators.firstOrNull { it.id == id } }
    }
    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> {
        storyArcLookups += id
        return lookUp { storyArcs.firstOrNull { it.id == id } }
    }
    override suspend fun findComicBookReleasesInRange(
        from: CalendarDate,
        to: CalendarDate,
        publisherNames: Set<String>,
    ): Result<List<ComicBook>> {
        requestedWeeks += ComicBookReleaseWeek(from, to)
        requestedPublishers += publisherNames
        gatesByWeekStart[from]?.await()
        publisherNames.forEach { gatesByPublisher[it]?.await() }
        releasesError?.let { return Result.Failure(it) }
        publisherNames.firstNotNullOfOrNull { releasesErrorsByPublisher[it] }?.let { return Result.Failure(it) }
        return Result.Success(comicBooksByWeekStart[from] ?: comicBooks)
    }

    private suspend fun <T : Any> lookUp(find: () -> T?): Result<T> {
        lookupGate?.await()
        lookupErrors.removeFirstOrNull()?.let { return Result.Failure(it) }
        lookupError?.let { return Result.Failure(it) }
        return find()?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
    }
}

/** Type-ahead catalog search over in-memory lists, matching names case-insensitively. */
class MockComicBookCatalogSearchRepository : ComicBookCatalogSearchRepository {
    val publishers = mutableListOf<ComicBookPublisher>()
    val series = mutableListOf<ComicBookSeriesSummary>()

    /** Queries passed to [searchPublishers] and [searchSeries], in call order. */
    val publisherQueries = mutableListOf<String>()
    val seriesQueries = mutableListOf<Pair<String, PublisherId?>>()

    val storyArcs = mutableListOf<StoryArcRef>()
    val storyArcQueries = mutableListOf<String>()

    var searchError: ApplicationError? = null

    /** Issues to link a scan to by hand, by (series, number) (FIX-93). */
    val issues = mutableMapOf<Pair<ComicBookSeriesId, String>, List<ComicBook>>()
    val issueQueries = mutableListOf<Pair<ComicBookSeriesId, String>>()

    override suspend fun searchIssues(
        seriesId: ComicBookSeriesId,
        issueNumber: String,
    ): Result<List<ComicBook>> {
        issueQueries += seriesId to issueNumber
        return searchError?.let { Result.Failure(it) } ?: Result.Success(issues[seriesId to issueNumber].orEmpty())
    }

    /** Issues the catalog lists under a barcode (FIX-101). */
    val issuesByBarcode = mutableMapOf<String, List<ComicBook>>()
    val barcodeQueries = mutableListOf<String>()

    override suspend fun searchIssuesByBarcode(barcode: String): Result<List<ComicBook>> {
        barcodeQueries += barcode
        return searchError?.let { Result.Failure(it) } ?: Result.Success(issuesByBarcode[barcode].orEmpty())
    }

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> {
        storyArcQueries += query
        searchError?.let { return Result.Failure(it) }
        return Result.Success(storyArcs.filter { it.name.contains(query, ignoreCase = true) })
    }

    override suspend fun searchPublishers(query: String): Result<List<ComicBookPublisher>> {
        publisherQueries += query
        searchError?.let { return Result.Failure(it) }
        return Result.Success(publishers.filter { it.name.contains(query, ignoreCase = true) })
    }

    override suspend fun searchSeries(
        query: String,
        publisherId: PublisherId?,
    ): Result<List<ComicBookSeriesSummary>> {
        seriesQueries += query to publisherId
        searchError?.let { return Result.Failure(it) }
        return Result.Success(
            series.filter { it.displayName.contains(query, ignoreCase = true) && (publisherId == null || it.publisher.id == publisherId) },
        )
    }
}

/**
 * Behaves like the offline-first collection repository: [entries] is observable and can be swapped
 * mid-test, and scans are queued as pending entries — on the device by default, as while roaming.
 */
class MockComicBookCollectionRepository :
    ComicBookCollectionRepository,
    ComicBookScanRepository {
    val entries = MutableStateFlow(emptyList<ComicBookCollectionEntry>())

    var refreshCount = 0
    var refreshError: ApplicationError? = null
    var refreshGate: CompletableDeferred<Unit>? = null

    /** Ids passed to [removeComicBookCollectionEntry], in call order. */
    val removed = mutableListOf<ComicBookCollectionEntryId>()
    var removeError: ApplicationError? = null

    /** Full barcodes passed to [queueComicBookScan], in call order. */
    val queuedBarcodes = mutableListOf<String>()

    /** Target containers passed to [queueComicBookScan], in the same order as [queuedBarcodes]. */
    val queuedTargetContainerIds = mutableListOf<ContainerId?>()

    /** True: queued in the device outbox (roaming). False: sent straight to the server (at home). */
    var queueOnDevice = true
    var queueError: ApplicationError? = null

    override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = entries
    override suspend fun refreshComicBookCollection(): Result<Unit> {
        refreshCount++
        refreshGate?.await()
        return refreshError?.let { Result.Failure(it) } ?: Result.Success(Unit)
    }
    override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> {
        removed += id
        return removeError?.let { Result.Failure(it) } ?: Result.Success(Unit)
    }
    override suspend fun queueComicBookScan(
        barcode: ComicBookBarcode,
        targetContainerId: ContainerId?,
    ): Result<ComicBookCollectionEntry> {
        queueError?.let { return Result.Failure(it) }
        queuedBarcodes += barcode.fullBarcode
        queuedTargetContainerIds += targetContainerId
        val entry = Fixtures.comicBookCollectionEntry(
            id = ComicBookCollectionEntryId("local-${queuedBarcodes.size}"),
            scannedBarcode = barcode.fullBarcode,
            state = ComicBookCollectionEntryLifecycleState.PENDING,
            isQueuedOnDevice = queueOnDevice,
            containerId = targetContainerId,
        )
        entries.value = entries.value + entry
        return Result.Success(entry)
    }
}

/**
 * Behaves like the cached container repository: [containers] and [slotMap] are observable, and
 * create/rename/relabel/delete update them as the real one does after the server confirms.
 * Use [failingMoves] to reject moves of specific entries.
 */
class MockContainerRepository : ContainerRepository {
    val containers = MutableStateFlow(emptyList<Container>())

    /** The locally saved grid layout: container id per slot, null for an empty slot. */
    val slotMap = MutableStateFlow(emptyList<String?>())

    val moves = mutableListOf<Pair<ComicBookCollectionEntryId, ContainerId>>()
    val removedFromContainer = mutableListOf<ComicBookCollectionEntryId>()
    val createdContainers = mutableListOf<Pair<String, ContainerKind>>()
    val renames = mutableListOf<Pair<ContainerId, String>>()
    val labelUpdates = mutableListOf<Pair<ContainerId, ContainerLabel?>>()
    val deletedContainers = mutableListOf<ContainerId>()
    val entrySorts = mutableListOf<Pair<ContainerId, ComicBookCollectionSortSpec>>()
    val savedSlotMaps = mutableListOf<List<String?>>()
    var refreshContainersCount = 0
    var refreshContainersGate: CompletableDeferred<Unit>? = null
    var failingMoves = emptySet<ComicBookCollectionEntryId>()

    /** What a move in [failingMoves] fails with. */
    var failingMoveError: ApplicationError = ApplicationError.Unexpected("move failed")
    var createContainerError: ApplicationError? = null
    var renameError: ApplicationError? = null
    var labelError: ApplicationError? = null
    var deleteError: ApplicationError? = null
    var removeFromContainerError: ApplicationError? = null
    var entrySortError: ApplicationError? = null
    var moveGate: CompletableDeferred<Unit>? = null

    /** Every divider added: (box, draft, position). */
    val addedDividers = mutableListOf<Triple<ContainerId, ComicBookDividerDraft, Int>>()

    /** Every divider moved: (divider, position). */
    val movedDividers = mutableListOf<Pair<ComicBookDividerId, Int>>()
    val removedDividers = mutableListOf<ComicBookDividerId>()

    /** What changing a divider fails with, as when the server can't be reached; null for no failure. */
    var dividerError: ApplicationError? = null

    /** Holds a divider move until completed, to see it shown before it's saved. */
    var dividerMoveGate: CompletableDeferred<Unit>? = null

    override suspend fun addDivider(
        id: ContainerId,
        draft: ComicBookDividerDraft,
        position: Int,
    ): Result<Container> {
        addedDividers += Triple(id, draft, position)
        dividerError?.let { return Result.Failure(it) }
        val divider = ComicBookDivider(ComicBookDividerId("divider-${addedDividers.size}"), draft.title, draft.color, position)
        return updateContainer(id) { it.copy(dividers = it.dividers + divider) }
    }

    override suspend fun updateDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        draft: ComicBookDividerDraft,
    ): Result<Container> {
        dividerError?.let { return Result.Failure(it) }
        return updateContainer(id) { box ->
            box.copy(dividers = box.dividers.map { if (it.id == dividerId) it.copy(title = draft.title, color = draft.color) else it })
        }
    }

    override suspend fun moveDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
        position: Int,
    ): Result<Container> {
        dividerMoveGate?.await()
        movedDividers += dividerId to position
        dividerError?.let { return Result.Failure(it) }
        return updateContainer(id) { box -> box.copy(dividers = box.dividers.map { if (it.id == dividerId) it.copy(position = position) else it }) }
    }

    override suspend fun removeDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
    ): Result<Container> {
        removedDividers += dividerId
        dividerError?.let { return Result.Failure(it) }
        return updateContainer(id) { box -> box.copy(dividers = box.dividers.filterNot { it.id == dividerId }) }
    }

    override fun observeContainers(): Flow<List<Container>> = containers

    /** The whole library's order, as the account has it (FIX-99). */
    val librarySort = MutableStateFlow(ComicBookCollectionSortSpec())

    /** Every library order saved. */
    val librarySorts = mutableListOf<ComicBookCollectionSortSpec>()

    /** What saving the library's order fails with, as when the server can't be reached; null for no failure. */
    var librarySortError: ApplicationError? = null

    override fun observeLibrarySort(): Flow<ComicBookCollectionSortSpec> = librarySort

    override suspend fun updateLibrarySort(sort: ComicBookCollectionSortSpec): Result<Unit> {
        librarySorts += sort
        librarySortError?.let { return Result.Failure(it) }
        librarySort.value = sort
        return Result.Success(Unit)
    }
    override suspend fun refreshContainers(): Result<Unit> {
        refreshContainersCount++
        refreshContainersGate?.await()
        return Result.Success(Unit)
    }
    override suspend fun createContainer(
        name: String,
        kind: ContainerKind,
        clientMutationId: String?,
    ): Result<Container> {
        createdContainers += name to kind
        createContainerError?.let { return Result.Failure(it) }
        val created = Container(NEW_CONTAINER_ID, name, kind, entryCount = 0, createdAtEpochMillis = 0)
        containers.update { it + created }
        return Result.Success(created)
    }
    override suspend fun renameContainer(
        id: ContainerId,
        newName: String,
    ): Result<Container> {
        renames += id to newName
        renameError?.let { return Result.Failure(it) }
        return updateContainer(id) { it.copy(name = newName) }
    }
    override suspend fun updateContainerLabel(
        id: ContainerId,
        label: ContainerLabel?,
    ): Result<Container> {
        labelUpdates += id to label
        labelError?.let { return Result.Failure(it) }
        return updateContainer(id) { it.copy(label = label) }
    }
    override suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit> = Result.Success(Unit)
    override suspend fun updateContainerEntrySort(
        id: ContainerId,
        sort: ComicBookCollectionSortSpec,
    ): Result<Container> {
        entrySorts += id to sort
        entrySortError?.let { return Result.Failure(it) }
        return updateContainer(id) { it.copy(entrySort = sort) }
    }
    override suspend fun deleteContainer(id: ContainerId): Result<Unit> {
        deletedContainers += id
        deleteError?.let { return Result.Failure(it) }
        containers.update { list -> list.filter { it.id != id } }
        return Result.Success(Unit)
    }
    override suspend fun moveComicBookCollectionEntryToContainer(
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ): Result<ComicBookCollectionEntry> {
        moveGate?.await()
        moves += comicBookCollectionEntryId to containerId
        return if (comicBookCollectionEntryId in failingMoves) {
            Result.Failure(failingMoveError)
        } else {
            val moved = Fixtures.comicBookCollectionEntry(
                comicBookCollectionEntryId,
                state = ComicBookCollectionEntryLifecycleState.IN_BOX,
                containerId = containerId,
            )
            Result.Success(moved)
        }
    }
    override suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry> {
        removedFromContainer += comicBookCollectionEntryId
        return removeFromContainerError?.let { Result.Failure(it) }
            ?: Result.Success(Fixtures.comicBookCollectionEntry(comicBookCollectionEntryId, state = ComicBookCollectionEntryLifecycleState.IN_STACK))
    }
    override fun observeContainerSlotMap(): Flow<List<String?>> = slotMap
    override suspend fun updateContainerSlotMap(map: List<String?>) {
        savedSlotMaps += map
        slotMap.value = map
    }

    private fun updateContainer(
        id: ContainerId,
        change: (Container) -> Container,
    ): Result<Container> {
        val existing = containers.value.firstOrNull { it.id == id } ?: return Result.Failure(ApplicationError.NotFound)
        val updated = change(existing)
        containers.update { list -> list.map { if (it.id == id) updated else it } }
        return Result.Success(updated)
    }

    companion object {
        /** Id given to every container made through [createContainer]. */
        val NEW_CONTAINER_ID = ContainerId("new-container")
    }
}

/** Offline-first sync status. Starts at home (server reachable, nothing queued); set [state] to simulate roaming. */
class MockSyncRepository : SyncRepository {
    override val state = MutableStateFlow(SyncState(isServerReachable = true, pendingChanges = 0, lastSyncedAtEpochMillis = null))
    var syncCount = 0
    override suspend fun syncNow(): Result<Unit> {
        syncCount++
        return Result.Success(Unit)
    }
}

/**
 * Behaves like the token-backed session repository: restoring signs in when a saved session
 * exists, sign-in succeeds unless [signInError] is set, and every call is recorded. Set
 * [restoreGate] to hold the startup restore in flight.
 */
class MockSessionRepository : SessionRepository {
    override val isSignedIn = MutableStateFlow(false)
    var hasSavedSession = false
    var restoreGate: CompletableDeferred<Unit>? = null
    var signInError: ApplicationError? = null
    var restoreCount = 0
    var signOutCount = 0
    val signInIdTokens = mutableListOf<String>()

    override suspend fun restoreSession(): Boolean {
        restoreCount++
        restoreGate?.await()
        if (hasSavedSession) isSignedIn.value = true
        return hasSavedSession
    }
    override suspend fun signInWithGoogle(idToken: String): Result<Unit> {
        signInIdTokens += idToken
        signInError?.let { return Result.Failure(it) }
        isSignedIn.value = true
        return Result.Success(Unit)
    }
    override suspend fun signOut() {
        signOutCount++
        isSignedIn.value = false
    }
}

/**
 * In-memory pull list that behaves like the local key-value store: entries, pick-ups and skips
 * are observable, pick-ups and skips are kept per week, and every toggle is recorded.
 */
class MockPullListRepository : PullListRepository {
    val entries = MutableStateFlow(emptyList<PullListEntry>())
    var refreshes = 0
    val pickUpToggles = mutableListOf<Pair<CalendarDate, ComicBookId>>()
    val skipToggles = mutableListOf<Pair<CalendarDate, ComicBookId>>()
    private val pickUpsByWeekStart = mutableMapOf<CalendarDate, MutableStateFlow<Set<ComicBookId>>>()
    private val skipsByWeekStart = mutableMapOf<CalendarDate, MutableStateFlow<Set<ComicBookId>>>()

    private fun pickUps(weekStart: CalendarDate) = pickUpsByWeekStart.getOrPut(weekStart) { MutableStateFlow(emptySet()) }
    private fun skips(weekStart: CalendarDate) = skipsByWeekStart.getOrPut(weekStart) { MutableStateFlow(emptySet()) }

    override fun observePullList(): Flow<List<PullListEntry>> = entries
    override suspend fun addToPullList(entry: PullListEntry) = entries.update { if (entry in it) it else it + entry }
    override suspend fun removeFromPullList(entry: PullListEntry) = entries.update { it - entry }
    override suspend fun refreshPullList(): Result<Unit> {
        refreshes++
        return Result.Success(Unit)
    }
    override suspend fun isComicBookOnPullList(comicBook: ComicBook): Boolean = entries.value.any { it.matches(comicBook) }
    override fun observeThisWeekPickUps(weekStart: CalendarDate): Flow<Set<ComicBookId>> = pickUps(weekStart)
    override suspend fun togglePickedUp(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) {
        pickUpToggles += weekStart to comicBookId
        pickUps(weekStart).update { if (comicBookId in it) it - comicBookId else it + comicBookId }
    }
    override fun observeThisWeekSkips(weekStart: CalendarDate): Flow<Set<ComicBookId>> = skips(weekStart)
    override suspend fun toggleSkipped(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
    ) {
        skipToggles += weekStart to comicBookId
        skips(weekStart).update { if (comicBookId in it) it - comicBookId else it + comicBookId }
    }
}

/** The user's arcs list in memory, as the server keeps it: one copy of a Metron arc, sorted by name. */
class MockUserStoryArcRepository : UserStoryArcRepository {
    val arcs = MutableStateFlow(emptyList<UserStoryArc>())
    val attached = mutableListOf<Pair<UserStoryArcId, List<ComicBookCollectionEntryId>>>()
    val detached = mutableListOf<Pair<UserStoryArcId, ComicBookCollectionEntryId>>()
    val deleted = mutableListOf<UserStoryArcId>()
    var refreshCount = 0

    /** Applies to every call that would reach the server. */
    var error: ApplicationError? = null

    /** Holds attaching in flight. */
    var attachGate: CompletableDeferred<Unit>? = null

    val sort = MutableStateFlow(UserStoryArcSort.DEFAULT)

    override fun observeSort(): Flow<UserStoryArcSort> = sort
    override suspend fun saveSort(sort: UserStoryArcSort): Result<Unit> {
        error?.let { return Result.Failure(it) }
        this.sort.value = sort
        return Result.Success(Unit)
    }
    override fun observeArcs(): Flow<List<UserStoryArc>> = arcs
    override suspend fun refreshArcs(): Result<Unit> {
        refreshCount++
        return error?.let { Result.Failure(it) } ?: Result.Success(Unit)
    }
    override suspend fun createArc(draft: UserStoryArcDraft): Result<UserStoryArc> {
        error?.let { return Result.Failure(it) }
        val arc = UserStoryArc(
            UserStoryArcId("arc-${arcs.value.size + 1}"),
            draft.name,
            draft.description,
            draft.imageUrl,
            draft.color,
            draft.catalogId,
            draft.alias,
        )
        arcs.update { (it + arc).sortedBy { a -> a.name.lowercase() } }
        return Result.Success(arc)
    }
    override suspend fun updateArc(
        id: UserStoryArcId,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc> {
        error?.let { return Result.Failure(it) }
        val arc = UserStoryArc(id, draft.name, draft.description, draft.imageUrl, draft.color, draft.catalogId, draft.alias)
        arcs.update { list -> list.map { if (it.id == id) arc else it } }
        return Result.Success(arc)
    }
    override suspend fun deleteArc(id: UserStoryArcId): Result<Unit> {
        error?.let { return Result.Failure(it) }
        deleted += id
        arcs.update { list -> list.filterNot { it.id == id } }
        return Result.Success(Unit)
    }
    override suspend fun attachArc(
        id: UserStoryArcId,
        entryIds: List<ComicBookCollectionEntryId>,
    ): Result<Unit> {
        attachGate?.await()
        error?.let { return Result.Failure(it) }
        attached += id to entryIds
        return Result.Success(Unit)
    }
    override suspend fun detachArc(
        id: UserStoryArcId,
        entryId: ComicBookCollectionEntryId,
    ): Result<Unit> {
        error?.let { return Result.Failure(it) }
        detached += id to entryId
        return Result.Success(Unit)
    }
}

/** The user's comic aliases (FEAT-48); records what was saved. [gate] holds saves back, [error] fails them. */
class MockComicBookAliasRepository : ComicBookAliasRepository {
    val saved = mutableListOf<Pair<ComicBookId, ComicBookAlias>>()
    var error: ApplicationError? = null
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun saveAlias(
        comicBookId: ComicBookId,
        alias: ComicBookAlias,
    ): Result<Unit> {
        gate?.await()
        error?.let { return Result.Failure(it) }
        saved += comicBookId to alias
        return Result.Success(Unit)
    }
}

/** Records links made and undone by hand (FIX-93). Set [error] to make every change fail. */
class MockComicBookCollectionLinkRepository : ComicBookCollectionLinkRepository {
    val linked = mutableListOf<Pair<ComicBookCollectionEntryId, ComicBookId>>()
    val unlinked = mutableListOf<ComicBookCollectionEntryId>()
    var error: ApplicationError? = null

    /** When set, links wait on it, so a test can look at the state mid-link. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun linkComicBookCollectionEntry(
        entryId: ComicBookCollectionEntryId,
        comicBookId: ComicBookId,
    ): Result<Unit> {
        gate?.await()
        linked += entryId to comicBookId
        return error?.let { Result.Failure(it) } ?: Result.Success(Unit)
    }

    override suspend fun unlinkComicBookCollectionEntry(entryId: ComicBookCollectionEntryId): Result<Unit> {
        unlinked += entryId
        return error?.let { Result.Failure(it) } ?: Result.Success(Unit)
    }
}

/** Runs every step of a task in turn, except those after [stopAfter] of them, as if it was stopped then (FEAT-52). */
class MockAsyncTaskRunnerRepository : AsyncTaskRunnerRepository {
    /** (kind, subject, steps) for every task run. */
    val runs = mutableListOf<Triple<AsyncTaskKind, String?, Int>>()
    var stopAfter = Int.MAX_VALUE

    override suspend fun <T, R> runEach(
        kind: AsyncTaskKind,
        subject: String?,
        items: Collection<T>,
        step: suspend (T) -> Result<R>,
    ): Map<T, Result<R>> {
        runs += Triple(kind, subject, items.size)
        return items.take(stopAfter).associateWith { step(it) }
    }
}
