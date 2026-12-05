package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId

class LookupStoryArcInCatalogUseCase(private val comicBookCatalogRepository: ComicBookCatalogRepository) {
    suspend operator fun invoke(id: StoryArcId): Result<StoryArc> = comicBookCatalogRepository.findStoryArcById(id)
}
