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
    /** Keyed by [storyArcKey]: Metron arcs by their number, as caches before FEAT-45 already are. */
    @SerialName("arcs") val storyArcs: Map<String, StoryArcDto> = emptyMap(),
)

/** An arc's key in [CachedComicBookCollection.storyArcs]: the bare number for Metron, else "source:number". */
internal fun storyArcKey(
    id: Long,
    source: String?,
): String = if (source == null) id.toString() else "$source:$id"
