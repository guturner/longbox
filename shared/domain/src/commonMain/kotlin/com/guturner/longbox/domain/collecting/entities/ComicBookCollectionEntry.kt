package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef

/**
 * One physical comic book in the collection. Two copies of the same issue are two entries
 * (e.g. Cover A and a 1:25 variant), which is why the owned cover is tracked here.
 */
data class ComicBookCollectionEntry(
    val id: ComicBookCollectionEntryId,
    val scannedBarcode: String,
    val state: ComicBookCollectionEntryLifecycleState,
    val comicBook: ComicBook?,
    /** Name of the cover this copy has, when the barcode identifies a variant. */
    val ownedCoverName: String?,
    val addedAtEpochMillis: Long,
    /** Scanned while away from home and still waiting in the device outbox. */
    val isQueuedOnDevice: Boolean = false,
    val copyCount: Int = 1,
    val containerId: ContainerId? = null,
    /** Denormalized container name for display without an extra lookup. */
    val containerName: String? = null,
    /** Arcs from the user's list attached to this copy by hand, by name (FEAT-33). */
    val userStoryArcs: List<UserStoryArcRef> = emptyList(),
)
