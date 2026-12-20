package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Saves how the whole library is ordered, for every device on the account (FIX-99); no levels is the default order. */
class SortLibraryUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(sort: ComicBookCollectionSortSpec): Result<Unit> = containerRepository.updateLibrarySort(sort)
}
