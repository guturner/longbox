package com.guturner.longbox.data.collecting.entities

import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The last comic book collection the server returned, kept so it can be browsed while away from home. */
@Serializable
data class CachedComicBookCollection(
    val entries: List<ComicBookCollectionEntryDto>,
    val syncedAtEpochMillis: Long,
    val creators: Map<Long, ComicBookCreatorDto> = emptyMap(),
    @SerialName("arcs") val storyArcs: Map<Long, StoryArcDto> = emptyMap(),
)
