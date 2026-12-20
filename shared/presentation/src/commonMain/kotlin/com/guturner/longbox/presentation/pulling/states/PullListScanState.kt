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
    /**
     * The catalog couldn't be reached for the UPCs, even after retrying (FIX-100), so [upcs] holds only what the
     * weekly listing had, usually nothing. The lookup can be tried again.
     */
    val lookupFailed: Boolean = false,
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
    /** Reads taken before their comic's UPCs loaded (FIX-100), matched as the UPCs come in. */
    val pendingScans: List<PendingScan> = emptyList(),
) {
    val scannedCount: Int get() = items.count { it.isScanned }

    /**
     * The comic [read] is for, preferring one not yet scanned when several share the code: first by the full
     * 12-digit code and 5-digit add-on, then by the 12-digit code alone as a prefix (for publishers whose Metron
     * UPC includes the add-on when the scanner only returned the main code). Leading zeros are ignored.
     *
     * While any UPCs are still loading, only the full code counts: issues of a series share the 12-digit code, so
     * a main-code match then could be the wrong issue, with the right one not loaded yet (FIX-100).
     */
    internal fun match(read: PendingScan): PullListScanItem? {
        val stillLoading = items.any { it.isLoading }
        val normMain = read.mainCode.trimStart('0')
        val normFull = read.addOn?.let { (read.mainCode + it).trimStart('0') }
        val normalized = items.associate { item -> item.comicBook.id to item.upcs.map { it.trimStart('0') } }

        fun firstOf(matches: List<PullListScanItem>) = matches.firstOrNull { !it.isScanned } ?: matches.firstOrNull()
        return normFull?.let { full -> firstOf(items.filter { full in normalized.getValue(it.comicBook.id) }) }
            ?: if (stillLoading) null else firstOf(items.filter { item -> normalized.getValue(item.comicBook.id).any { it.startsWith(normMain) } })
    }

    internal fun withItem(
        id: ComicBookId,
        change: (PullListScanItem) -> PullListScanItem,
    ): PullListScanState = copy(items = items.map { if (it.comicBook.id == id) change(it) else it })
}

/** A barcode read while scanning the pull list, as the camera reported it. */
data class PendingScan(
    val mainCode: String,
    val addOn: String? = null,
)

/** Cover A's UPC, then each variant's, without blanks or repeats. */
internal fun ComicBook.allUpcs(): List<String> = (listOf(upc, coverA.upc) + variantCovers.map { it.upc })
    .filterNotNull()
    .filter { it.isNotBlank() }
    .distinct()
