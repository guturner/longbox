package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.common.Result

/**
 * Searches the story arc catalogs `integrations.yml` lists, in order (FEAT-45): the first that finds something
 * answers. One that finds nothing or fails, such as when ComicVine's hourly budget is spent, passes to the next.
 * When none finds anything, the answer is an empty list, or the last failure if every catalog failed.
 */
class SearchStoryArcsUseCase(private val catalogs: List<StoryArcCatalogRepository>) {
    suspend operator fun invoke(query: String): Result<List<StoryArcRef>> {
        var failure: Result.Failure? = null
        var answered = false
        for (catalog in catalogs) {
            when (val found = catalog.searchStoryArcs(query)) {
                is Result.Success -> if (found.value.isNotEmpty()) return found else answered = true
                is Result.Failure -> failure = found
            }
        }
        // No catalog listed means story arcs are switched off, so there's nothing to find.
        return failure.takeUnless { answered } ?: Result.Success(emptyList())
    }
}
