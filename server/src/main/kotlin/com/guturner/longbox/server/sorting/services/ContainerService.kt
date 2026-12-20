package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ContainerAutoName
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.EntryEventPublisher
import com.guturner.longbox.server.collecting.ports.EntryMoveResult
import com.guturner.longbox.server.sorting.events.ContainerEvent
import com.guturner.longbox.server.sorting.events.ContainerEventPublisher
import com.guturner.longbox.server.sorting.ports.ContainerStore
import com.guturner.longbox.server.sorting.ports.DividerChange
import java.time.Instant
import java.util.UUID

class ContainerService(
    private val store: ContainerStore,
    private val entryEvents: EntryEventPublisher,
    private val containerEvents: ContainerEventPublisher,
    private val now: () -> Instant = Instant::now,
    /** The account's comics, for naming a container left unnamed from the titles inside (FEAT-37). */
    private val listEntries: suspend (userId: UUID) -> List<ComicBookCollectionEntry> = { emptyList() },
    /** The account's arc aliases, for naming a container sorted by them (FEAT-46). */
    private val arcAliases: suspend (userId: UUID) -> StoryArcAliases = { StoryArcAliases.NONE },
) {
    private val autoNamer = ContainerAutoNamer(store, arcAliases, listEntries)
    private val dividerFitter = DividerFitter(store)

    suspend fun list(userId: UUID): List<Container> = store.list(userId)

    suspend fun create(
        userId: UUID,
        name: String,
        kind: ContainerKind,
        clientMutationId: String? = null,
    ): Result<Container> {
        Container.nameProblem(name)?.let { return invalid(it) }
        val id = UUID.randomUUID()
        // Left blank, it names itself (FEAT-37); new and empty, it has no titles to go by yet.
        val autoNamed = name.isBlank()
        val given = if (autoNamed) ContainerAutoName.placeholder(kind) else name.trim()
        return runCatching { store.insert(userId, id, given, kind, autoNamed) }
            .fold(
                onSuccess = { container ->
                    containerEvents.publish(ContainerEvent.Created(id, now(), container.name, kind.name))
                    Result.Success(container)
                },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "insert failed")) },
            )
    }

    suspend fun rename(
        userId: UUID,
        id: UUID,
        newName: String,
    ): Result<Container> {
        Container.nameProblem(newName)?.let { return invalid(it) }
        val existing = store.find(userId, id) ?: return Result.Failure(ApplicationError.NotFound)
        // Cleared, it goes back to naming itself from the titles inside, in the order it shows them (FEAT-37).
        val autoNamed = newName.isBlank()
        val name = if (autoNamed) autoNamer.nameFor(userId, existing) else newName.trim()
        return runCatching { store.rename(userId, id, name, autoNamed) }
            .fold(
                onSuccess = { updated ->
                    if (updated == null) return Result.Failure(ApplicationError.NotFound)
                    containerEvents.publish(ContainerEvent.Renamed(id, now(), existing.name, name))
                    Result.Success(updated)
                },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "rename failed")) },
            )
    }

    suspend fun reorderContainers(
        userId: UUID,
        ids: List<UUID>,
    ): Result<Unit> = runCatching { store.reorder(userId, ids) }
        .fold(
            onSuccess = { Result.Success(Unit) },
            onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "reorder failed")) },
        )

    /**
     * Saves the account's shelf layout. [ids] is read row by row (index i is slot i, null is
     * empty); ids that no longer exist count as empty, since another device may have deleted them.
     */
    suspend fun updateLayout(
        userId: UUID,
        ids: List<UUID?>,
        onlyIfUnarranged: Boolean = false,
    ): Result<List<Container>> {
        if (ids.size > MAX_SHELF_SLOTS) return Result.Failure(ApplicationError.InvalidInput("That shelf layout is too big."))
        val placed = ids.filterNotNull()
        if (placed.size != placed.toSet().size) {
            return Result.Failure(ApplicationError.InvalidInput("A container can only sit in one spot on the shelves."))
        }
        return runCatching { store.updateLayout(userId, ids, onlyIfUnarranged) }
            .fold(
                onSuccess = { Result.Success(it) },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "updateLayout failed")) },
            )
    }

    /** Saves how a container's comics are ordered, for every device on the account (FIX-64). */
    suspend fun updateEntrySort(
        userId: UUID,
        id: UUID,
        sort: ComicBookCollectionSortSpec,
    ): Result<Container> {
        sortProblem(sort)?.let { return it }
        return runCatching {
            val updated = store.updateEntrySort(userId, id, sort) ?: return Result.Failure(ApplicationError.NotFound)
            // A container left unnamed is named again from its first and last titles in the new order (FEAT-37).
            autoNamer.rename(userId, updated)
        }.fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "updateEntrySort failed")) },
        )
    }

    /** The order the user's whole library shows in (FIX-99); empty until they've chosen one, for the default order. */
    suspend fun librarySort(userId: UUID): Result<ComicBookCollectionSortSpec> = runCatching { store.librarySort(userId) }
        .fold(
            onSuccess = { Result.Success(it) },
            onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "librarySort failed")) },
        )

    /** Saves how the user's whole library is ordered, for every device on the account (FIX-99); no levels is the default order. */
    suspend fun updateLibrarySort(
        userId: UUID,
        sort: ComicBookCollectionSortSpec,
    ): Result<ComicBookCollectionSortSpec> {
        sortProblem(sort)?.let { return it }
        return runCatching { store.saveLibrarySort(userId, sort) }
            .fold(
                onSuccess = { Result.Success(sort) },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "updateLibrarySort failed")) },
            )
    }

    /** Why [sort] can't be saved: too many levels, or a field twice. */
    private fun sortProblem(sort: ComicBookCollectionSortSpec): Result.Failure? = if (sort.isValid) {
        null
    } else {
        Result.Failure(ApplicationError.InvalidInput("Sort by up to ${ComicBookCollectionSortSpec.MAX_LEVELS} different fields."))
    }

    suspend fun updateLabel(
        userId: UUID,
        id: UUID,
        label: ContainerLabel?,
    ): Result<Container> {
        return runCatching { store.updateLabel(userId, id, label) }
            .fold(
                onSuccess = { updated ->
                    if (updated == null) return Result.Failure(ApplicationError.NotFound)
                    Result.Success(updated)
                },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "updateLabel failed")) },
            )
    }

    suspend fun delete(
        userId: UUID,
        id: UUID,
    ): Result<Unit> = if (store.delete(userId, id)) {
        containerEvents.publish(ContainerEvent.Deleted(id, now()))
        Result.Success(Unit)
    } else {
        Result.Failure(ApplicationError.NotFound)
    }

    suspend fun moveComicBookCollectionEntry(
        userId: UUID,
        eId: UUID,
        cId: UUID,
    ): Result<ComicBookCollectionEntry> {
        val container = store.find(userId, cId) ?: return Result.Failure(ApplicationError.NotFound)
        val leaving = autoNamer.containerOf(userId, eId)
        val entry = when (val moved = store.moveEntry(userId, eId, cId)) {
            is EntryMoveResult.Moved -> moved.entry

            // Checked again here, not just on the device: another device may have filled it (FIX-72).
            is EntryMoveResult.ContainerFull ->
                return Result.Failure(ApplicationError.InvalidInput("${moved.containerName} is full (${moved.capacity} comics). Pick another container."))

            EntryMoveResult.NotFound -> return Result.Failure(ApplicationError.NotFound)
        }
        entryEvents.publish(
            ComicBookCollectionEntryEvent.MovedToContainer(
                entryId = eId,
                occurredAt = now(),
                containerId = cId,
                containerKind = container.kind.name,
            ),
        )
        // Both ends changed: the comic left one container and joined another (FEAT-37).
        if (leaving != cId) {
            autoNamer.refresh(userId, leaving)
            // A divider left past the end of the box it came out of moves to the end (FEAT-47).
            dividerFitter.contentsChanged(userId, leaving)
        }
        autoNamer.refresh(userId, cId)
        return Result.Success(entry)
    }

    suspend fun removeComicBookCollectionEntryFromContainer(
        userId: UUID,
        eId: UUID,
    ): Result<ComicBookCollectionEntry> {
        val leaving = autoNamer.containerOf(userId, eId)
        val entry = store.removeFromContainer(userId, eId) ?: return Result.Failure(ApplicationError.NotFound)
        entryEvents.publish(ComicBookCollectionEntryEvent.RemovedFromContainer(entryId = eId, occurredAt = now()))
        autoNamer.refresh(userId, leaving)
        dividerFitter.contentsChanged(userId, leaving)
        return Result.Success(entry)
    }

    /** Puts a divider in a box at [position] (FEAT-47); answers the box as it now stands. */
    suspend fun addDivider(
        userId: UUID,
        cId: UUID,
        draft: ComicBookDividerDraft,
        position: Int,
    ): Result<Container> {
        draft.problem?.let { return invalid(it) }
        if (position !in 0..MAX_SHELF_SLOTS) return invalid(POSITION_MESSAGE)
        return dividerChange("addDivider") { store.insertDivider(userId, cId, UUID.randomUUID(), draft.trimmed(), position) }
    }

    /** Changes what a divider says and its colour; its position stays. */
    suspend fun updateDivider(
        userId: UUID,
        cId: UUID,
        dId: UUID,
        draft: ComicBookDividerDraft,
    ): Result<Container> {
        draft.problem?.let { return invalid(it) }
        return dividerChange("updateDivider") { store.updateDivider(userId, cId, dId, draft.trimmed()) }
    }

    suspend fun moveDivider(
        userId: UUID,
        cId: UUID,
        dId: UUID,
        position: Int,
    ): Result<Container> {
        if (position !in 0..MAX_SHELF_SLOTS) return invalid(POSITION_MESSAGE)
        return dividerChange("moveDivider") { store.moveDivider(userId, cId, dId, position) }
    }

    suspend fun removeDivider(
        userId: UUID,
        cId: UUID,
        dId: UUID,
    ): Result<Container> = dividerChange("removeDivider") { store.deleteDivider(userId, cId, dId) }

    private suspend fun dividerChange(
        action: String,
        change: suspend () -> DividerChange,
    ): Result<Container> {
        val done = runCatching { change() }.getOrElse { return Result.Failure(ApplicationError.Unexpected(it.message ?: "$action failed")) }
        return when (done) {
            is DividerChange.Changed -> Result.Success(done.container)

            DividerChange.NotFound -> Result.Failure(ApplicationError.NotFound)

            DividerChange.NotABox -> invalid("Dividers go in boxes, not stacks.")

            // Checked here as well as on the device: another device may have filled the box.
            is DividerChange.Full -> invalid("${done.containerName} is full, so there's no room for a divider.")
        }
    }

    private fun invalid(message: String) = Result.Failure(ApplicationError.InvalidInput(message))
}

private const val POSITION_MESSAGE = "That isn't a place in the box."

/** Far more shelf slots than anyone fills by hand; keeps a bad request from writing a huge grid. */
internal const val MAX_SHELF_SLOTS = 10_000
