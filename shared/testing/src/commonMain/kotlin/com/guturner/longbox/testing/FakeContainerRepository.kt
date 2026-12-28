package com.guturner.longbox.testing

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.BoxContents
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Behaves like the cached container repository: [containers] and [slotMap] are observable, and
 * create/rename/relabel/delete update them as the real one does after the server confirms. A comic moved is moved on
 * the server: it shows in its container, and counts in it, once the [collection] and the containers are refreshed.
 * Kept by the rules [ContainerRepositoryContract] holds both this and the real one to. Use [failingMoves] to reject
 * moves of specific entries.
 */
class FakeContainerRepository(
    private val collection: FakeComicBookCollectionRepository = FakeComicBookCollectionRepository(),
    initial: List<Container> = emptyList(),
) : ContainerRepository {
    val containers = MutableStateFlow(initial)

    /** The locally saved grid layout: container id per slot, null for an empty slot. */
    val slotMap = MutableStateFlow(emptyList<String?>())

    var refreshContainersCount = 0

    /** How many more comics the server has in each container than [containers] say, until they're refreshed. */
    private val uncounted = mutableMapOf<ContainerId, Int>()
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

    private var containersCreated = 0
    private var dividersAdded = 0

    /** What changing a divider fails with, as when the server can't be reached; null for no failure. */
    var dividerError: ApplicationError? = null

    /** Holds a divider move until completed, to see it shown before it's saved. */
    var dividerMoveGate: CompletableDeferred<Unit>? = null

    override suspend fun addDivider(
        id: ContainerId,
        draft: ComicBookDividerDraft,
        position: Int,
    ): Result<Container> {
        dividerError?.let { return Result.Failure(it) }
        val divider = ComicBookDivider(ComicBookDividerId("divider-${++dividersAdded}"), draft.title, draft.color, position)
        return updateContainer(id) { it.copy(dividers = fit(it, it.dividers + divider, placed = divider.id)) }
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
        dividerError?.let { return Result.Failure(it) }
        return updateContainer(id) { box ->
            box.copy(dividers = fit(box, box.dividers.map { if (it.id == dividerId) it.copy(position = position) else it }, placed = dividerId))
        }
    }

    override suspend fun removeDivider(
        id: ContainerId,
        dividerId: ComicBookDividerId,
    ): Result<Container> {
        dividerError?.let { return Result.Failure(it) }
        return updateContainer(id) { box -> box.copy(dividers = box.dividers.filterNot { it.id == dividerId }) }
    }

    /** Each divider in a place of its own and none past the end, as the server keeps them. */
    private fun fit(
        box: Container,
        dividers: List<ComicBookDivider>,
        placed: ComicBookDividerId,
    ): List<ComicBookDivider> = BoxContents.fit(
        dividers,
        comicCount = maxOf(
            box.entryCount,
            collection.entries.value.count {
                it.containerId == box.id
            },
        ),
        placed = placed,
    )

    override fun observeContainers(): Flow<List<Container>> = containers

    /** The whole library's order, as the account has it (FIX-99). */
    val librarySort = MutableStateFlow(ComicBookCollectionSortSpec())

    /** What saving the library's order fails with, as when the server can't be reached; null for no failure. */
    var librarySortError: ApplicationError? = null

    override fun observeLibrarySort(): Flow<ComicBookCollectionSortSpec> = librarySort

    override suspend fun updateLibrarySort(sort: ComicBookCollectionSortSpec): Result<Unit> {
        librarySortError?.let { return Result.Failure(it) }
        librarySort.value = sort
        return Result.Success(Unit)
    }
    override suspend fun refreshContainers(): Result<Unit> {
        refreshContainersCount++
        refreshContainersGate?.await()
        containers.update { all -> all.map { it.copy(entryCount = it.entryCount + (uncounted.remove(it.id) ?: 0)) } }
        return Result.Success(Unit)
    }
    override suspend fun createContainer(
        name: String,
        kind: ContainerKind,
        clientMutationId: String?,
    ): Result<Container> {
        createContainerError?.let { return Result.Failure(it) }
        val created = Container(
            ContainerId("new-container-${++containersCreated}"),
            name,
            kind,
            entryCount = 0,
            createdAtEpochMillis = 0,
            sortOrder = generateSequence(1) { it + 1 }.first { slot -> containers.value.none { it.sortOrder == slot } },
        )
        containers.update { it + created }
        return Result.Success(created)
    }
    override suspend fun renameContainer(
        id: ContainerId,
        newName: String,
    ): Result<Container> {
        renameError?.let { return Result.Failure(it) }
        return updateContainer(id) { it.copy(name = newName) }
    }
    override suspend fun updateContainerLabel(
        id: ContainerId,
        label: ContainerLabel?,
    ): Result<Container> {
        labelError?.let { return Result.Failure(it) }
        return updateContainer(id) { it.copy(label = label) }
    }
    override suspend fun reorderContainers(orderedIds: List<ContainerId>): Result<Unit> {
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
        return Result.Success(Unit)
    }
    override suspend fun updateContainerEntrySort(
        id: ContainerId,
        sort: ComicBookCollectionSortSpec,
    ): Result<Container> {
        entrySortError?.let { return Result.Failure(it) }
        return updateContainer(id) { it.copy(entrySort = sort) }
    }
    override suspend fun deleteContainer(id: ContainerId): Result<Unit> {
        deleteError?.let { return Result.Failure(it) }
        if (containers.value.none { it.id == id }) return Result.Failure(ApplicationError.NotFound)
        containers.update { list -> list.filter { it.id != id } }
        // Its comics stay in the collection, back in the stack.
        collection.entries.value.filter { it.containerId == id }.forEach { comic ->
            collection.changeOnServer(comic.id) { it.copy(state = ComicBookCollectionEntryLifecycleState.IN_STACK, containerId = null) }
        }
        return Result.Success(Unit)
    }
    override suspend fun moveComicBookCollectionEntryToContainer(
        comicBookCollectionEntryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ): Result<ComicBookCollectionEntry> {
        moveGate?.await()
        if (comicBookCollectionEntryId in failingMoves) return Result.Failure(failingMoveError)
        val container = containers.value.firstOrNull { it.id == containerId } ?: return Result.Failure(ApplicationError.NotFound)
        val filed = if (container.kind ==
            ContainerKind.STACK
        ) {
            ComicBookCollectionEntryLifecycleState.IN_STACK
        } else {
            ComicBookCollectionEntryLifecycleState.IN_BOX
        }
        val moved = entry(comicBookCollectionEntryId, filed, containerId)
        collection.changeOnServer(comicBookCollectionEntryId) { it.copy(state = moved.state, containerId = containerId) }
        recount(comicBookCollectionEntryId, to = containerId)
        return Result.Success(moved)
    }
    override suspend fun removeComicBookCollectionEntryFromContainer(comicBookCollectionEntryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry> {
        removeFromContainerError?.let { return Result.Failure(it) }
        val unsorted = entry(comicBookCollectionEntryId, ComicBookCollectionEntryLifecycleState.IN_STACK, containerId = null)
        collection.changeOnServer(comicBookCollectionEntryId) { it.copy(state = unsorted.state, containerId = null) }
        recount(comicBookCollectionEntryId, to = null)
        return Result.Success(unsorted)
    }

    private fun entry(
        id: ComicBookCollectionEntryId,
        state: ComicBookCollectionEntryLifecycleState,
        containerId: ContainerId?,
    ) = ComicBookCollectionEntry(id, "", state, comicBook = null, ownedCoverName = null, addedAtEpochMillis = 0, containerId = containerId)

    /** One fewer in the container the entry [id] leaves and one more in the one it goes [to], once they're refreshed. */
    private fun recount(
        id: ComicBookCollectionEntryId,
        to: ContainerId?,
    ) {
        collection.containerOf(id)?.let { uncounted[it] = (uncounted[it] ?: 0) - 1 }
        to?.let { uncounted[it] = (uncounted[it] ?: 0) + 1 }
    }

    override fun observeContainerSlotMap(): Flow<List<String?>> = slotMap
    override suspend fun updateContainerSlotMap(map: List<String?>) {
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
}
