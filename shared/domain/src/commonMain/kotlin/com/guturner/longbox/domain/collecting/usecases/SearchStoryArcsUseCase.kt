package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result

/**
 * Searches the first story arc catalog `integrations.yml` lists (FEAT-45). If it fails, such as when ComicVine's
 * hourly budget is spent, the next one answers instead.
 */
class SearchStoryArcsUseCase(private val catalogs: List<StoryArcCatalogRepository>) {
    suspend operator fun invoke(query: String): Result<List<StoryArcRef>> {
        // No catalog listed: story arcs are switched off, so there's nothing to find.
        if (catalogs.isEmpty()) return Result.Success(emptyList())
        var failure: Result.Failure = Result.Failure(ApplicationError.NotFound)
        for (catalog in catalogs) {
            when (val found = catalog.searchStoryArcs(query)) {
                is Result.Success -> return found
                is Result.Failure -> failure = found
            }
        }
        return failure
    }
}
