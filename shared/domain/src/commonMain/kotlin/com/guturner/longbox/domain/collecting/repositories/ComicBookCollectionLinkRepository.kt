package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result

/**
 * Scans the catalog can't match, linked to their comic by hand (FIX-93). A link belongs to the account and is kept
 * on the server: it files every copy with the same barcode, now and on later scans, and the copies keep the barcode
 * actually scanned, so the catalog's mistake stays visible.
 */
interface ComicBookCollectionLinkRepository {
    /** Files [entryId], and the account's other copies with its barcode, as [comicBookId]. */
    suspend fun linkComicBookCollectionEntry(
        entryId: ComicBookCollectionEntryId,
        comicBookId: ComicBookId,
    ): Result<Unit>

    /** Undoes the link for [entryId]'s barcode: its copies go back to being looked up in the catalog. */
    suspend fun unlinkComicBookCollectionEntry(entryId: ComicBookCollectionEntryId): Result<Unit>
}
