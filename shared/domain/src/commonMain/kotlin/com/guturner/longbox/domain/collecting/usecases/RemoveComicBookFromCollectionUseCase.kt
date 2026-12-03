package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result

class RemoveComicBookFromCollectionUseCase(
    private val comicBookCollectionRepository: ComicBookCollectionRepository,
) {
    suspend operator fun invoke(id: ComicBookCollectionEntryId): Result<Unit> = comicBookCollectionRepository.removeComicBookCollectionEntry(id)
}
