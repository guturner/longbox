package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.contract.sorting.dtos.SaveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.mappers.ContainerMapper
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
import com.guturner.longbox.server.collecting.persistence.EntryMoveResult
import com.guturner.longbox.server.sorting.events.ContainerEvent
import com.guturner.longbox.server.sorting.events.ContainerEventPublisher
import com.guturner.longbox.server.sorting.persistence.ContainerStore
import com.guturner.longbox.server.sorting.persistence.DividerChange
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
        if (name.trim().length > 100) {
            return Result.Failure(ApplicationError.InvalidInput(NAME_LENGTH_MESSAGE))
        }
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
        containerId: String,
        newName: String,
    ): Result<Container> {
        val id = runCatching { UUID.fromString(containerId) }.getOrNull()
            ?: return Result.Failure(ApplicationError.NotFound)
        if (newName.trim().length > 100) {
            return Result.Failure(ApplicationError.InvalidInput(NAME_LENGTH_MESSAGE))
        }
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
        containerIds: List<String>,
    ): Result<Unit> {
        val ids = containerIds.mapNotNull { runCatching { UUID.fromString(it) }.getOrNull() }
        if (ids.size != containerIds.size) return Result.Failure(ApplicationError.InvalidInput("One of those containers no longer exists."))
        return runCatching { store.reorder(userId, ids) }
            .fold(
                onSuccess = { Result.Success(Unit) },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "reorder failed")) },
            )
    }

    /**
     * Saves the account's shelf layout. [slots] is read row by row (index i is slot i, null is
     * empty); ids that no longer exist count as empty, since another device may have deleted them.
     */
    suspend fun updateLayout(
        userId: UUID,
        slots: List<String?>,
        onlyIfUnarranged: Boolean = false,
    ): Result<List<Container>> {
        if (slots.size > MAX_SHELF_SLOTS) return Result.Failure(ApplicationError.InvalidInput("That shelf layout is too big."))
        val ids = slots.map { slot ->
            if (slot == null) {
                null
            } else {
                runCatching { UUID.fromString(slot) }.getOrNull()
                    ?: return Result.Failure(ApplicationError.InvalidInput("One of those containers no longer exists."))
            }
        }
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
        containerId: String,
        levels: List<EntrySortLevelDto>,
    ): Result<Container> {
        val id = runCatching { UUID.fromString(containerId) }.getOrNull()
            ?: return Result.Failure(ApplicationError.NotFound)
        val sort = when (val read = asValidSort(levels)) {
            is Result.Success -> read.value
            is Result.Failure -> return read
        }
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
        levels: List<EntrySortLevelDto>,
    ): Result<ComicBookCollectionSortSpec> {
        val sort = when (val read = asValidSort(levels)) {
            is Result.Success -> read.value
            is Result.Failure -> return read
        }
        return runCatching { store.saveLibrarySort(userId, sort) }
            .fold(
                onSuccess = { Result.Success(sort) },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "updateLibrarySort failed")) },
            )
    }

    /** [levels] as a sort, refused when one names no field or there are too many. */
    private fun asValidSort(levels: List<EntrySortLevelDto>): Result<ComicBookCollectionSortSpec> {
        val sort = ContainerMapper.asEntrySort(levels)
        if (sort.levels.size != levels.size) return Result.Failure(ApplicationError.InvalidInput("Unknown sort field."))
        if (!sort.isValid) {
            return Result.Failure(ApplicationError.InvalidInput("Sort by up to ${ComicBookCollectionSortSpec.MAX_LEVELS} different fields."))
        }
        return Result.Success(sort)
    }

    suspend fun updateLabel(
        userId: UUID,
        containerId: String,
        label: ContainerLabel?,
    ): Result<Container> {
        val id = runCatching { UUID.fromString(containerId) }.getOrNull()
            ?: return Result.Failure(ApplicationError.NotFound)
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
        containerId: String,
    ): Result<Unit> {
        val id = runCatching { UUID.fromString(containerId) }.getOrNull()
            ?: return Result.Failure(ApplicationError.NotFound)
        return if (store.delete(userId, id)) {
            containerEvents.publish(ContainerEvent.Deleted(id, now()))
            Result.Success(Unit)
        } else {
            Result.Failure(ApplicationError.NotFound)
        }
    }

    suspend fun moveComicBookCollectionEntry(
        userId: UUID,
        entryId: String,
        containerId: String,
    ): Result<ComicBookCollectionEntry> {
        val eId = runCatching { UUID.fromString(entryId) }.getOrNull()
            ?: return Result.Failure(ApplicationError.NotFound)
        val cId = runCatching { UUID.fromString(containerId) }.getOrNull()
            ?: return Result.Failure(ApplicationError.NotFound)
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
        entryId: String,
    ): Result<ComicBookCollectionEntry> {
        val eId = runCatching { UUID.fromString(entryId) }.getOrNull()
            ?: return Result.Failure(ApplicationError.NotFound)
        val leaving = autoNamer.containerOf(userId, eId)
        val entry = store.removeFromContainer(userId, eId) ?: return Result.Failure(ApplicationError.NotFound)
        entryEvents.publish(ComicBookCollectionEntryEvent.RemovedFromContainer(entryId = eId, occurredAt = now()))
        autoNamer.refresh(userId, leaving)
        dividerFitter.contentsChanged(userId, leaving)
        return Result.Success(entry)
    }

    /** Puts a divider in a box at [request]'s position (FEAT-47); answers the box as it now stands. */
    suspend fun addDivider(
        userId: UUID,
        containerId: String,
        request: SaveComicBookDividerRequest,
    ): Result<Container> {
        val cId = uuidOf(containerId) ?: return Result.Failure(ApplicationError.NotFound)
        val draft = dividerDraftOf(request) ?: return invalid(dividerProblemWith(request))
        if (request.position !in 0..MAX_SHELF_SLOTS) return invalid(POSITION_MESSAGE)
        return dividerChange("addDivider") { store.insertDivider(userId, cId, UUID.randomUUID(), draft, request.position) }
    }

    /** Changes what a divider says and its colour; its position stays. */
    suspend fun updateDivider(
        userId: UUID,
        containerId: String,
        dividerId: String,
        request: SaveComicBookDividerRequest,
    ): Result<Container> {
        val cId = uuidOf(containerId) ?: return Result.Failure(ApplicationError.NotFound)
        val dId = uuidOf(dividerId) ?: return Result.Failure(ApplicationError.NotFound)
        val draft = dividerDraftOf(request) ?: return invalid(dividerProblemWith(request))
        return dividerChange("updateDivider") { store.updateDivider(userId, cId, dId, draft) }
    }

    suspend fun moveDivider(
        userId: UUID,
        containerId: String,
        dividerId: String,
        position: Int,
    ): Result<Container> {
        val cId = uuidOf(containerId) ?: return Result.Failure(ApplicationError.NotFound)
        val dId = uuidOf(dividerId) ?: return Result.Failure(ApplicationError.NotFound)
        if (position !in 0..MAX_SHELF_SLOTS) return invalid(POSITION_MESSAGE)
        return dividerChange("moveDivider") { store.moveDivider(userId, cId, dId, position) }
    }

    suspend fun removeDivider(
        userId: UUID,
        containerId: String,
        dividerId: String,
    ): Result<Container> {
        val cId = uuidOf(containerId) ?: return Result.Failure(ApplicationError.NotFound)
        val dId = uuidOf(dividerId) ?: return Result.Failure(ApplicationError.NotFound)
        return dividerChange("removeDivider") { store.deleteDivider(userId, cId, dId) }
    }

    /** The checked, trimmed divider, or null when the colour isn't one the app knows or the title is too long. */
    private fun dividerDraftOf(request: SaveComicBookDividerRequest): ComicBookDividerDraft? =
        ContainerMapper.asComicBookDividerDraft(request)?.takeIf { it.problem == null }?.trimmed()

    private fun dividerProblemWith(request: SaveComicBookDividerRequest): String =
        ContainerMapper.asComicBookDividerDraft(request)?.problem ?: "That isn't one of the divider colours."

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

    private fun uuidOf(id: String): UUID? = runCatching { UUID.fromString(id) }.getOrNull()

    private fun invalid(message: String) = Result.Failure(ApplicationError.InvalidInput(message))
}

private const val POSITION_MESSAGE = "That isn't a place in the box."

private const val NAME_LENGTH_MESSAGE = "Names can be up to 100 characters."

/** Far more shelf slots than anyone fills by hand; keeps a bad request from writing a huge grid. */
internal const val MAX_SHELF_SLOTS = 10_000
