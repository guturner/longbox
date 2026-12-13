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
    /** The catalog didn't recognise the barcode, so the comic was chosen by hand (FIX-93). */
    val linkedByHand: Boolean = false,
)

/** `PUT /api/v1/collection/{entryId}/link`: files the copy, and every copy with its barcode, as [comicId] (FIX-93). */
@Serializable
data class LinkEntryRequest(val comicId: Long)

@Serializable
data class CollectionResponse(val entries: List<ComicBookCollectionEntryDto>)
