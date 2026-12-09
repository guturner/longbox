package com.guturner.longbox.server.collecting.services

import java.util.UUID

/**
 * Told when the comics in a container change from this side: a comic removed from the collection, or a scan the
 * catalog has just resolved (FEAT-37: an unnamed container renames itself from its titles). Declared here and
 * implemented by sorting, so collecting and scanning never depend on sorting and the features stay free of cycles.
 * Implementations never throw: the change that caused the call has already happened.
 */
interface ContainerContentsListener {
    /** The container [userId]'s comic [entryId] is in, if any; asked before the comic goes, to tell [contentsChanged]. */
    suspend fun containerOf(
        userId: UUID,
        entryId: UUID,
    ): UUID?

    /** [containerId]'s comics changed; null when the comic wasn't in one. */
    suspend fun contentsChanged(
        userId: UUID,
        containerId: UUID?,
    )

    /** The comic [entryId] changed (say, the catalog found its title), so whatever container it's in changed too. */
    suspend fun entryChanged(entryId: UUID)
}
