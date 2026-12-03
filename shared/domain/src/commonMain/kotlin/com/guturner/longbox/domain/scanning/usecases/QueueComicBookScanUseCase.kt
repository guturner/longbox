package com.guturner.longbox.domain.scanning.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult

class QueueComicBookScanUseCase(
    private val comicBookCollectionRepository: ComicBookCollectionRepository,
) {
    suspend operator fun invoke(
        mainCode: String,
        addOn: String?,
        targetContainerId: ContainerId? = null,
    ): Result<ComicBookCollectionEntry> =
        when (val parsed = ComicBookBarcode.parse(mainCode, addOn)) {
            is ComicBookBarcodeParseResult.Invalid -> Result.Failure(ApplicationError.InvalidBarcode(parsed.error))
            is ComicBookBarcodeParseResult.Valid -> comicBookCollectionRepository.queueComicBookScan(parsed.barcode, targetContainerId)
        }
}
