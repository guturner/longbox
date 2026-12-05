package com.guturner.longbox.domain

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class MockComicBookCollectionRepository(initial: List<ComicBookCollectionEntry> = emptyList()) :
    ComicBookCollectionRepository,
    ComicBookScanRepository {
    val entries = MutableStateFlow(initial)
    val scanned = mutableListOf<ComicBookBarcode>()

    override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = entries
    override suspend fun refreshComicBookCollection(): Result<Unit> = Result.Success(Unit)

    override suspend fun queueComicBookScan(
        barcode: ComicBookBarcode,
        targetContainerId: ContainerId?,
    ): Result<ComicBookCollectionEntry> {
        scanned += barcode

        val entry = ComicBookCollectionEntry(
            ComicBookCollectionEntryId("s${scanned.size}"),
            barcode.fullBarcode,
            ComicBookCollectionEntryLifecycleState.PENDING,
            null,
            null,
            0,
        )
        entries.value += entry

        return Result.Success(entry)
    }

    override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit> {
        entries.value = entries.value.filterNot { it.id == id }
        return Result.Success(Unit)
    }
}

class MockComicBookBarcodeRepository(private val byCode: Map<String, ComicBook>) : ComicBookBarcodeRepository {
    val queried = mutableListOf<String>()

    override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> {
        queried += barcode
        return Result.Success(byCode[barcode])
    }
}
