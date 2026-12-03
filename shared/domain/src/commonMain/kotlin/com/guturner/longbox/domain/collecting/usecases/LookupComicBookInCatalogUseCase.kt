package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result

class LookupComicBookInCatalogUseCase(
    private val comicBookCatalogRepository: ComicBookCatalogRepository,
) {
    suspend operator fun invoke(id: ComicBookId): Result<ComicBook> = comicBookCatalogRepository.findComicBookById(id)
}