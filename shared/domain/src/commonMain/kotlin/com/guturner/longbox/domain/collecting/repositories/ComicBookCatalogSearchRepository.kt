package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher

/** Type-ahead lookups against the comic book catalog, used to build pull list entries and the arcs list. */
interface ComicBookCatalogSearchRepository {

    /** Publishers whose name contains [query]. */
    suspend fun searchPublishers(query: String): Result<List<ComicBookPublisher>>

    /**
     * Series whose name contains [query], optionally limited to one publisher. With a
     * [publisherId], a blank [query] lists that publisher's series.
     */
    suspend fun searchSeries(
        query: String,
        publisherId: PublisherId? = null,
    ): Result<List<ComicBookSeriesSummary>>

    /** Story arcs and events whose name contains [query] (FEAT-33). */
    suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>>
}
