package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Saves how one container's comics are ordered, for every device on the account (FIX-64). */
class SortContainerUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(
        id: ContainerId,
        sort: ComicBookCollectionSortSpec,
    ): Result<Container> = containerRepository.updateContainerEntrySort(id, sort)
}
