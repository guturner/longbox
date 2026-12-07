package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.contract.sorting.mappers.ContainerMapper
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.collecting.events.EntryEventPublisher
import com.guturner.longbox.server.collecting.persistence.EntryMoveResult
import com.guturner.longbox.server.sorting.events.ContainerEvent
import com.guturner.longbox.server.sorting.events.ContainerEventPublisher
import com.guturner.longbox.server.sorting.persistence.ContainerStore
import java.time.Instant
import java.util.UUID

class ContainerService(
    private val store: ContainerStore,
    private val entryEvents: EntryEventPublisher,
    private val containerEvents: ContainerEventPublisher,
    private val now: () -> Instant = Instant::now,
) {

    suspend fun list(userId: UUID): List<Container> = store.list(userId)

    suspend fun create(
        userId: UUID,
        name: String,
        kind: ContainerKind,
        clientMutationId: String? = null,
    ): Result<Container> {
        if (name.isBlank() || name.length > 100) {
            return Result.Failure(ApplicationError.InvalidInput(NAME_LENGTH_MESSAGE))
        }
        val id = UUID.randomUUID()
        return runCatching { store.insert(userId, id, name.trim(), kind) }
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
        if (newName.isBlank() || newName.length > 100) {
            return Result.Failure(ApplicationError.InvalidInput(NAME_LENGTH_MESSAGE))
        }
        val existing = store.find(userId, id) ?: return Result.Failure(ApplicationError.NotFound)
        return runCatching { store.rename(userId, id, newName.trim()) }
            .fold(
                onSuccess = { updated ->
                    if (updated == null) return Result.Failure(ApplicationError.NotFound)
                    containerEvents.publish(ContainerEvent.Renamed(id, now(), existing.name, newName.trim()))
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
        val sort = ContainerMapper.asEntrySort(levels)
        if (sort.levels.size != levels.size) return Result.Failure(ApplicationError.InvalidInput("Unknown sort field."))
        if (!sort.isValid) {
            return Result.Failure(ApplicationError.InvalidInput("Sort by up to ${ComicBookCollectionSortSpec.MAX_LEVELS} different fields."))
        }
        return runCatching { store.updateEntrySort(userId, id, sort) }
            .fold(
                onSuccess = { updated -> updated?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound) },
                onFailure = { Result.Failure(ApplicationError.Unexpected(it.message ?: "updateEntrySort failed")) },
            )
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
        return Result.Success(entry)
    }

    suspend fun removeComicBookCollectionEntryFromContainer(
        userId: UUID,
        entryId: String,
    ): Result<ComicBookCollectionEntry> {
        val eId = runCatching { UUID.fromString(entryId) }.getOrNull()
            ?: return Result.Failure(ApplicationError.NotFound)
        val entry = store.removeFromContainer(userId, eId) ?: return Result.Failure(ApplicationError.NotFound)
        entryEvents.publish(ComicBookCollectionEntryEvent.RemovedFromContainer(entryId = eId, occurredAt = now()))
        return Result.Success(entry)
    }
}

private const val NAME_LENGTH_MESSAGE = "Names must be 1 to 100 characters."

/** Far more shelf slots than anyone fills by hand; keeps a bad request from writing a huge grid. */
internal const val MAX_SHELF_SLOTS = 10_000
