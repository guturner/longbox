package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.domain.sorting.results.ContainerRoom
import kotlinx.coroutines.flow.first

/**
 * Checks a box has room before comics are scanned or moved into it, so a full box can be refused
 * with a warning instead of overfilling (FIX-72). The server enforces the same limit; this check
 * lets the clients warn first, and works offline.
 *
 * A box's contents count every comic this device knows is in it, scans still queued on the device
 * included, or the box's last known [com.guturner.longbox.domain.sorting.entities.Container.entryCount]
 * if that's higher.
 */
class CheckContainerRoomUseCase(
    private val comicBookCollectionRepository: ComicBookCollectionRepository,
    private val containerRepository: ContainerRepository,
) {
    /**
     * @param movingEntryIds comics already in the collection to move in; ones already in the box don't count
     * @param newComics comics not yet in the collection to scan in
     */
    suspend operator fun invoke(
        containerId: ContainerId,
        movingEntryIds: Collection<ComicBookCollectionEntryId> = emptyList(),
        newComics: Int = 0,
    ): ContainerRoom {
        // An unknown container is the server's to refuse; it can't be full here.
        val container = containerRepository.observeContainers().first().firstOrNull { it.id == containerId } ?: return ContainerRoom.Fits
        // Its dividers take room too (FEAT-47).
        val capacity = container.capacity ?: return ContainerRoom.Fits

        val entries = comicBookCollectionRepository.observeComicBookCollectionEntries().first()
        val alreadyIn = entries.filter { it.containerId == containerId }.map { it.id }.toSet()
        val occupied = maxOf(alreadyIn.size, container.entryCount)
        val incoming = movingEntryIds.toSet().count { it !in alreadyIn } + newComics
        if (incoming == 0 || container.hasRoomFor(incoming, occupied)) return ContainerRoom.Fits

        return ContainerRoom.Full(
            container = container.copy(entryCount = occupied),
            room = (capacity - occupied).coerceAtLeast(0),
            incoming = incoming,
        )
    }
}
