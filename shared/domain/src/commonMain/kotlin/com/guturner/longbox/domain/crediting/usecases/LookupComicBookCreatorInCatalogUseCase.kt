package com.guturner.longbox.domain.crediting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator

class LookupComicBookCreatorInCatalogUseCase(
    private val comicBookCatalogRepository: ComicBookCatalogRepository,
) {
    suspend operator fun invoke(id: ComicBookCreatorId): Result<ComicBookCreator> = comicBookCatalogRepository.findComicBookCreatorById(id)
}
