package com.guturner.longbox.domain.scanning.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult

class QueueComicBookScanUseCase(private val comicBookScanRepository: ComicBookScanRepository) {
    suspend operator fun invoke(
        mainCode: String,
        addOn: String?,
        targetContainerId: ContainerId? = null,
    ): Result<ComicBookCollectionEntry> = when (val parsed = ComicBookBarcode.parse(mainCode, addOn)) {
        is ComicBookBarcodeParseResult.Invalid -> Result.Failure(ApplicationError.InvalidBarcode(parsed.error))
        is ComicBookBarcodeParseResult.Valid -> comicBookScanRepository.queueComicBookScan(parsed.barcode, targetContainerId)
    }
}
