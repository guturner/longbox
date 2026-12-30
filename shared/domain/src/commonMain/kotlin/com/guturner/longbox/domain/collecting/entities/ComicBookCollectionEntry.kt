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
    /**
     * The barcode as scanned or typed in; null for a comic added by its title and number, such as one from before
     * barcodes (FEAT-55). A copy without one always has its [comicBook], since that's how it was added.
     */
    val scannedBarcode: String?,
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
    /**
     * The catalog didn't recognise [scannedBarcode], so its comic was chosen by hand (FIX-93): the catalog's data
     * for this issue has a problem, usually a mistyped or missing barcode. [scannedBarcode] stays what was scanned.
     */
    val isLinkedByHand: Boolean = false,
    /** The user's own title and issue number for this issue (FEAT-48), the same on all their copies of it. */
    val alias: ComicBookAlias = ComicBookAlias.NONE,
    /** Still waiting on the catalog, with the lookup held until it's resumed (FEAT-52). */
    val isLookupPaused: Boolean = false,
) {
    /** The catalog's own barcode for the comic, when it differs from the one scanned (FIX-93); null when none was. */
    val catalogBarcode: String? get() = comicBook?.upc?.takeIf { scannedBarcode != null && it != scannedBarcode }

    /**
     * The title this copy sorts by under its alias (FEAT-48): the user's own for the issue, else the series' sort
     * name, as the title sort has it. Null until the catalog knows the comic.
     */
    val aliasedTitle: String? get() = comicBook?.let { alias.title ?: it.series.sortName }

    /** The issue number this copy sorts by under its alias (FEAT-48): the user's own, else the catalog's. Null until the catalog knows the comic. */
    val aliasedIssueNumber: ComicBookIssueNumber? get() = comicBook?.let { comic -> alias.issueNumber?.let(::ComicBookIssueNumber) ?: comic.issueNumber }
}
