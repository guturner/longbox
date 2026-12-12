package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId

/**
 * Finds an arc in the catalog its id comes from (FEAT-45), so arcs saved from Metron still open after story arcs
 * switch to ComicVine, as long as Metron is still enabled.
 */
class FindStoryArcUseCase(private val catalogs: List<StoryArcCatalogRepository>) {
    suspend operator fun invoke(id: StoryArcId): Result<StoryArc> {
        val catalog = catalogs.firstOrNull { it.source == id.source } ?: return Result.Failure(ApplicationError.NotFound)
        return catalog.findStoryArcById(id)
    }
}
