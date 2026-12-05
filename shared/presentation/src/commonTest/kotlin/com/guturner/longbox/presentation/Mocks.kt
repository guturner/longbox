package com.guturner.longbox.presentation

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.CalendarDate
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
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

/*
 * Shared test doubles for the presentation layer. Each one succeeds by default and records its
 * calls; set an *Error field to make the next call fail, and a gate to hold a call in flight
 * until the test completes it.
 */

/** Catalog lookups, by id and by release week. */
class MockComicBookCatalogRepository(var comicBooks: List<ComicBook> = emptyList()) : ComicBookCatalogRepository {
    /** Ids passed to [findComicBookById], in call order. */
    val lookups = mutableListOf<ComicBookId>()
    var lookupError: ApplicationError? = null
    var lookupGate: CompletableDeferred<Unit>? = null

    /** Weeks passed to [findComicBookReleasesInRange], in call order. */
    val requestedWeeks = mutableListOf<ComicBookReleaseWeek>()
    /** Per-week releases; weeks without an entry get [comicBooks]. */
    val comicBooksByWeekStart = mutableMapOf<CalendarDate, List<ComicBook>>()
    val gatesByWeekStart = mutableMapOf<CalendarDate, CompletableDeferred<Unit>>()
    var releasesError: ApplicationError? = null

    override suspend fun findComicBookById(id: ComicBookId): Result<ComicBook> {
        lookups += id
        lookupGate?.await()
        lookupError?.let { return Result.Failure(it) }
        return comicBooks.firstOrNull { it.id == id }?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
    }
    override suspend fun findComicBookReleasesInRange(from: CalendarDate, to: CalendarDate): Result<List<ComicBook>> {
        requestedWeeks += ComicBookReleaseWeek(from, to)
        gatesByWeekStart[from]?.await()
        releasesError?.let { return Result.Failure(it) }
        return Result.Success(comicBooksByWeekStart[from] ?: comicBooks)
    }
    override suspend fun findComicBookCreatorById(id: ComicBookCreatorId) = error("not needed")
    override suspend fun findStoryArcById(id: StoryArcId) = error("not needed")
}

/**
 * Behaves like the offline-first collection repository: [entries] is observable and can be swapped
 * mid-test, and scans are queued on the device as pending entries, as they are while roaming.
 */
class MockComicBookCollectionRepository : ComicBookCollectionRepository {
    val entries = MutableStateFlow(emptyList<ComicBookCollectionEntry>())

    var refreshCount = 0
    var refreshError: ApplicationError? = null
    var refreshGate: CompletableDeferred<Unit>? = null

    /** Ids passed to [removeComicBookCollectionEntry], in call order. */
    val removed = mutableListOf<ComicBookCollectionEntryId>()
    var removeError: ApplicationError? = null

    /** Full barcodes passed to [queueComicBookScan], in call order. */
    val queuedBarcodes = mutableListOf<String>()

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
    override suspend fun queueComicBookScan(barcode: ComicBookBarcode, targetContainerId: ContainerId?): Result<ComicBookCollectionEntry> {
        queuedBarcodes += barcode.fullBarcode
        val entry = Fixtures.comicBookCollectionEntry(
            id = ComicBookCollectionEntryId("local-${queuedBarcodes.size}"),
            scannedBarcode = barcode.fullBarcode,
            state = ComicBookCollectionEntryLifecycleState.PENDING,
            isQueuedOnDevice = true,
        )
        entries.value = entries.value + entry
        return Result.Success(entry)
    }
}

/** Records every container operation. Use [failingMoves] to reject moves of specific entries. */
class MockContainerRepository : ContainerRepository {
    val moves = mutableListOf<Pair<ComicBookCollectionEntryId, ContainerId>>()
    val removedFromContainer = mutableListOf<ComicBookCollectionEntryId>()
    val createdContainers = mutableListOf<Pair<String, ContainerKind>>()
    val entryOrders = mutableListOf<Pair<ContainerId, List<ComicBookCollectionEntryId>>>()
    var refreshContainersCount = 0
    var failingMoves = emptySet<ComicBookCollectionEntryId>()
    var createContainerError: ApplicationError? = null
    var removeFromContainerError: ApplicationError? = null
    var reorderEntriesError: ApplicationError? = null
    var moveGate: CompletableDeferred<Unit>? = null

    override fun observeContainers(): Flow<List<Container>> = flowOf(emptyList())
    override suspend fun refreshContainers(): Result<Unit> { refreshContainersCount++; return Result.Success(Unit) }
    override suspend fun createContainer(name: String, kind: ContainerKind, clientMutationId: String?): Result<Container> {
        createdContainers += name to kind
        return createContainerError?.let { Result.Failure(it) }
            ?: Result.Success(Container(NEW_CONTAINER_ID, name, kind, entryCount = 0, createdAtEpochMillis = 0))
    }
    override suspend fun renameContainer(id: ContainerId, newName: String): Result<Container> =
        Result.Failure(ApplicationError.Unexpected("stub"))
    override suspend fun updateContainerLabel(id: ContainerId, label: ContainerLabel?): Result<Container> =
        Result.Failure(ApplicationError.Unexpected("stub"))
    override suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit> = Result.Success(Unit)
    override suspend fun reorderComicBookCollectionEntriesInContainer(containerId: ContainerId, orderedComicBookCollectionEntryIds: List<ComicBookCollectionEntryId>): Result<Unit> {
        entryOrders += containerId to orderedComicBookCollectionEntryIds
        return reorderEntriesError?.let { Result.Failure(it) } ?: Result.Success(Unit)
    }
    override suspend fun deleteContainer(id: ContainerId): Result<Unit> = Result.Success(Unit)
    override suspend fun moveComicBookCollectionEntryToContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId, containerId: ContainerId): Result<ComicBookCollectionEntry> {
        moveGate?.await()
        moves += comicBookCollectionEntryId to containerId
        return if (comicBookCollectionEntryId in failingMoves) Result.Failure(ApplicationError.Unexpected("move failed"))
        else Result.Success(Fixtures.comicBookCollectionEntry(comicBookCollectionEntryId, state = ComicBookCollectionEntryLifecycleState.IN_BOX, containerId = containerId))
    }
    override suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry> {
        removedFromContainer += comicBookCollectionEntryId
        return removeFromContainerError?.let { Result.Failure(it) }
            ?: Result.Success(Fixtures.comicBookCollectionEntry(comicBookCollectionEntryId, state = ComicBookCollectionEntryLifecycleState.IN_STACK))
    }
    override fun observeContainerSlotMap(): Flow<List<String?>> = flowOf(emptyList())
    override suspend fun updateContainerSlotMap(map: List<String?>) = Unit

    companion object {
        /** Id given to every container made through [createContainer]. */
        val NEW_CONTAINER_ID = ContainerId("new-container")
    }
}
