package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId

/** One catalog of story arcs, such as Metron's or ComicVine's (FEAT-45). Its arc ids carry [source]. */
interface StoryArcCatalogRepository {
    val source: IntegrationId

    suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc>

    /** Story arcs and events whose name contains [query]. */
    suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>>
}
