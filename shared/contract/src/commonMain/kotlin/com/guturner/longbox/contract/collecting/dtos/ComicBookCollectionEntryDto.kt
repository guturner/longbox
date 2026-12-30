package com.guturner.longbox.contract.collecting.dtos

import com.guturner.longbox.contract.tagging.dtos.UserStoryArcRefDto
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ComicBookCollectionEntryDto(
    val id: String,
    /**
     * Empty, never missing or null, for a comic added without a barcode (FEAT-55): apps from before then need text here,
     * and couldn't read the whole collection without it.
     */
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
    /** The user's own title and issue number for the issue (FEAT-48); missing for none. */
    val alias: ComicBookAliasDto? = null,
    /** Its catalog lookup is held until it's resumed (FEAT-52). */
    val lookupPaused: Boolean = false,
)

/**
 * The user's own title and issue number for an issue (FEAT-48), each missing for none. `PUT
 * /api/v1/collection/comics/{comicId}/alias` saves it for every copy of the issue; one with neither takes it off.
 */
@Serializable
data class ComicBookAliasDto(
    val title: String? = null,
    val issueNumber: String? = null,
)

/** `PUT /api/v1/collection/{entryId}/link`: files the copy, and every copy with its barcode, as [comicId] (FIX-93). */
@Serializable
data class LinkEntryRequest(val comicId: Long)

/**
 * `POST /api/v1/collection/comics`: adds the catalog's comic [comicId], with no barcode (FEAT-55). [clientMutationId]
 * and [targetContainerId] work as a scan's do.
 */
@Serializable
data class AddComicBookRequest(
    val comicId: Long,
    val clientMutationId: String? = null,
    val targetContainerId: String? = null,
)

/**
 * `PUT /api/v1/collection/{entryId}/lookup`: pauses, resumes or stops a scan's catalog lookup (FEAT-52), answering the
 * entry as it now stands. [action] is PAUSE, RESUME or STOP.
 */
@Serializable
data class CatalogLookupRequest(val action: String)

@Serializable
data class CollectionResponse(val entries: List<ComicBookCollectionEntryDto>)
