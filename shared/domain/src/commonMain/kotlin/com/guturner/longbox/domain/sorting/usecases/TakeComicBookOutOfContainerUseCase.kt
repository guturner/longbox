package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Takes a comic out of its container; it stays in the collection, unsorted. */
class TakeComicBookOutOfContainerUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(entryId: ComicBookCollectionEntryId): Result<ComicBookCollectionEntry> =
        containerRepository.removeComicBookCollectionEntryFromContainer(entryId)
}
