package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Files a comic in a container. Callers check room first with [CheckContainerRoomUseCase]; the server checks again. */
class MoveComicBookToContainerUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(
        entryId: ComicBookCollectionEntryId,
        containerId: ContainerId,
    ): Result<ComicBookCollectionEntry> = containerRepository.moveComicBookCollectionEntryToContainer(entryId, containerId)
}
