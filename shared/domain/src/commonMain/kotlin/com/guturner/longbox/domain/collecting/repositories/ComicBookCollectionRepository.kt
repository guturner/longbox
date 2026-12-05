package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import kotlinx.coroutines.flow.Flow

interface ComicBookCollectionRepository {
    fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>>
    suspend fun refreshComicBookCollection(): Result<Unit>
    suspend fun queueComicBookScan(
        barcode: ComicBookBarcode,
        targetContainerId: ContainerId? = null,
    ): Result<ComicBookCollectionEntry>
    suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit>
}
