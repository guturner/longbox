package com.guturner.longbox.server.collecting.persistence

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import java.util.UUID

/**
 * Puts an entry into one of the user's containers. Containers belong to sorting, which implements
 * this, so collecting can file a new scan where the client asked without depending on sorting.
 */
interface EntryContainerAssigner {
    /** Returns the moved entry, or null when the entry or container isn't the user's. */
    suspend fun moveEntry(
        userId: UUID,
        entryId: UUID,
        containerId: UUID,
    ): ComicBookCollectionEntry?
}
