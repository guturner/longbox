package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result

/** Adds comics chosen from the catalog, with no barcode to scan (FEAT-55): those from before barcodes, say. */
interface ComicBookCollectionAddRepository {
    /**
     * Adds a copy of [comicBookId], filed in [targetContainerId] if given. Asking again after a failure never adds a
     * second copy, even if the first try did get through.
     */
    suspend fun addComicBook(
        comicBookId: ComicBookId,
        targetContainerId: ContainerId? = null,
    ): Result<Unit>
}
