package com.guturner.longbox.contract.collecting.dtos

import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorCreditDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookPublisherDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ComicBookDto(
    val id: Long,
    val publisher: ComicBookPublisherDto,
    val series: ComicBookSeriesDto,
    @SerialName("number") val issueNumber: String,
    val title: String? = null,
    val coverDate: String? = null,
    val storeDate: String? = null,
    val summary: String? = null,
    val coverA: ComicBookCoverDto,
    val variantCovers: List<ComicBookCoverDto> = emptyList(),
    val credits: List<ComicBookCreatorCreditDto> = emptyList(),
    val storyArcs: List<StoryArcRefDto> = emptyList(),
    val upc: String? = null,
)

/**
 * Most `publisher` parameters one `GET /api/v1/releases` accepts; each is a Metron request on a cold
 * cache. Clients with more split the week into several calls.
 */
const val MAX_RELEASE_PUBLISHERS = 20

@Serializable
data class ReleasesResponse(
    val from: String,
    val to: String,
    val comics: List<ComicBookDto>,
)
