package com.guturner.longbox.presentation.pulling.states

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek

/** One comic still to pick up, while scanning the pull list. */
data class PullListScanItem(
    val comicBook: ComicBook,
    /**
     * Every UPC the catalog has for the comic, Cover A's first, then each variant's. Metron's weekly releases
     * leave UPCs out, so these come from the comic's catalog record and stay empty until [isLoading] ends.
     */
    val upcs: List<String> = emptyList(),
    val isLoading: Boolean = true,
    /** Scanned this session, and so checked off the pull list. */
    val isScanned: Boolean = false,
) {
    /** The UPC to show: Cover A's, or the first variant's when Cover A has none. */
    val primaryUpc: String? get() = upcs.firstOrNull()
}

/**
 * A pull list scanning session (FIX-87): the comics that weren't checked off or skipped when it began, each
 * marked as it's scanned. Check-offs are saved as each comic is scanned, so leaving midway keeps them.
 */
data class PullListScanState(
    /** The week the session checks comics off for, even if the pull list moves to another week meanwhile. */
    val week: ComicBookReleaseWeek,
    val items: List<PullListScanItem> = emptyList(),
) {
    val scannedCount: Int get() = items.count { it.isScanned }

    internal fun withItem(
        id: ComicBookId,
        change: (PullListScanItem) -> PullListScanItem,
    ): PullListScanState = copy(items = items.map { if (it.comicBook.id == id) change(it) else it })
}

/** Cover A's UPC, then each variant's, without blanks or repeats. */
internal fun ComicBook.allUpcs(): List<String> = (listOf(upc, coverA.upc) + variantCovers.map { it.upc })
    .filterNotNull()
    .filter { it.isNotBlank() }
    .distinct()
