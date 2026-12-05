package com.guturner.longbox.presentation.scanning.states

import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.presentation.common.UiMessage
import com.guturner.longbox.presentation.scanning.constants.ScanMode

data class OwnershipCard(
    val title: String,
    val detail: String,
    val owned: Boolean,
    val barcode: ComicBookBarcode?,
)

data class DuplicateScan(
    val displayTitle: String,
    val copyCount: Int,
    val mainCode: String,
    val addOn: String?,
    /** When non-null, offer to move this entry into the target container instead of adding a copy. */
    val moveComicBookCollectionEntryId: ComicBookCollectionEntryId? = null,
    val moveContainerName: String? = null,
)

data class ScanFeedback(
    val code: String,
    val message: UiMessage,
)

data class ScanState(
    val mode: ScanMode = ScanMode.ADD,
    /** Most recent first; shown under the viewfinder so you can see the box going in. */
    val recent: List<ScanFeedback> = emptyList(),
    val sessionCount: Int = 0,
    /** Result of the last CHECK-mode scan. */
    val ownership: OwnershipCard? = null,
    val duplicatePending: DuplicateScan? = null,
    /** All available containers to pick from in ADD mode. */
    val containers: List<Container> = emptyList(),
    /** Where scanned comics will land in ADD mode; null = no container assignment. */
    val selectedContainerId: ContainerId? = null,
)
