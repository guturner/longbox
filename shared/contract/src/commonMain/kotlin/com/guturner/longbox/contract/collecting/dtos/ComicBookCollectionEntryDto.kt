package com.guturner.longbox.contract.collecting.dtos

import com.guturner.longbox.contract.tagging.dtos.UserStoryArcRefDto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ComicBookCollectionEntryDto(
    val id: String,
    @SerialName("scannedCode") val scannedBarcode: String,
    @SerialName("status") val state: String, // PENDING | IN_STACK | LOOKUP_FAILED | IN_BOX | DELETED
    @SerialName("comic") val comicBook: ComicBookDto? = null,
    val ownedCoverName: String? = null,
    val addedAtEpochMillis: Long,
    val copyCount: Int = 1,
    val containerId: String? = null,
    val containerName: String? = null,
    /** Arcs from the user's list attached to this copy by hand (FEAT-33). */
    val userStoryArcs: List<UserStoryArcRefDto> = emptyList(),
)

@Serializable
data class CollectionResponse(val entries: List<ComicBookCollectionEntryDto>)
