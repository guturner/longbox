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
    /** Who appears in the issue (FEAT-49). Missing until the `characters` provider has been asked, as for comics cached before FEAT-49. */
    val characters: List<CharacterRefDto>? = null,
)

/** A character in an issue (FEAT-49). [source] is the catalog [id] belongs to; missing means Metron, as for arcs. */
@Serializable
data class CharacterRefDto(
    val id: Long,
    val name: String,
    val source: String? = null,
)

@Serializable
data class ReleasesResponse(
    val from: String,
    val to: String,
    val comics: List<ComicBookDto>,
)
