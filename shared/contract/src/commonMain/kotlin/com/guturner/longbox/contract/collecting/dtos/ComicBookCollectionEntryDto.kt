package com.guturner.longbox.contract.collecting.dtos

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
    val containerName: String? = null
)

@Serializable
data class CollectionResponse(
    val entries: List<ComicBookCollectionEntryDto>
)

@Serializable
data class ReorderComicBookEntriesRequest(
    val entryIds: List<String>
)
