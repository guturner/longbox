package com.guturner.longbox.contract.collecting.dtos

import com.guturner.longbox.contract.crediting.dtos.ComicBookPublisherDto
import kotlinx.serialization.Serializable

/** `GET /api/v1/catalog/publishers?q=` */
@Serializable
data class PublisherSearchResponse(val publishers: List<ComicBookPublisherDto>)

/** `GET /api/v1/catalog/series?q=&publisherId=` */
@Serializable
data class SeriesSearchResponse(val series: List<ComicBookSeriesSummaryDto>)

@Serializable
data class ComicBookSeriesSummaryDto(
    val id: Long,
    val displayName: String,
    val publisher: ComicBookPublisherDto,
    val yearBegan: Int? = null,
    val issueCount: Int? = null,
)
