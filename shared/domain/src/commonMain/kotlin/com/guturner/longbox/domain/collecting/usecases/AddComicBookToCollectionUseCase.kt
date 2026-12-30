package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionAddRepository
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result

/** Adds a comic found in the catalog by its title and number to the collection, with no barcode (FEAT-55). */
class AddComicBookToCollectionUseCase(private val addRepository: ComicBookCollectionAddRepository) {
    suspend operator fun invoke(
        comicBookId: ComicBookId,
        targetContainerId: ContainerId? = null,
    ): Result<Unit> = addRepository.addComicBook(comicBookId, targetContainerId)
}
