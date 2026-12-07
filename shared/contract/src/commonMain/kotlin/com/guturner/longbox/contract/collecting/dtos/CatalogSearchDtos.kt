package com.guturner.longbox.contract.collecting.dtos

import com.guturner.longbox.contract.crediting.dtos.ComicBookPublisherDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import kotlinx.serialization.Serializable

/** `GET /api/v1/catalog/publishers?q=` */
@Serializable
data class PublisherSearchResponse(val publishers: List<ComicBookPublisherDto>)

/** `GET /api/v1/catalog/series?q=&publisherId=` */
@Serializable
data class SeriesSearchResponse(val series: List<ComicBookSeriesSummaryDto>)

/** `GET /api/v1/catalog/arcs?q=` (FEAT-33) */
@Serializable
data class StoryArcSearchResponse(val arcs: List<StoryArcRefDto>)

@Serializable
data class ComicBookSeriesSummaryDto(
    val id: Long,
    val displayName: String,
    val publisher: ComicBookPublisherDto,
    val yearBegan: Int? = null,
    val issueCount: Int? = null,
)
