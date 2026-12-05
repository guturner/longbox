package com.guturner.longbox.domain.scanning.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode

/** Where scanned barcodes go to become collection entries; looking them up happens later. */
interface ComicBookScanRepository {
    suspend fun queueComicBookScan(
        barcode: ComicBookBarcode,
        targetContainerId: ContainerId? = null,
    ): Result<ComicBookCollectionEntry>
}
