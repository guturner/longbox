package com.guturner.longbox.server.collecting.persistence

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import java.util.UUID

/**
 * Puts an entry into one of the user's containers. Containers belong to sorting, which implements
 * this, so collecting can file a new scan where the client asked without depending on sorting.
 */
interface EntryContainerAssigner {
    /** Files the entry in the container, unless it's a box with no room left (FIX-72). */
    suspend fun moveEntry(
        userId: UUID,
        entryId: UUID,
        containerId: UUID,
    ): EntryMoveResult

    /**
     * Files the entry in the user's "Overflow" long box, making one when there's none with room
     * (FIX-72). Returns the moved entry, or null when the entry isn't the user's.
     */
    suspend fun moveEntryToOverflow(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry?
}

/** What came of [EntryContainerAssigner.moveEntry]. */
sealed interface EntryMoveResult {
    data class Moved(val entry: ComicBookCollectionEntry) : EntryMoveResult

    /** The container is a box with no room left, so nothing changed. */
    data class ContainerFull(
        val containerName: String,
        val capacity: Int,
    ) : EntryMoveResult

    /** The entry or the container isn't the user's. */
    data object NotFound : EntryMoveResult
}
