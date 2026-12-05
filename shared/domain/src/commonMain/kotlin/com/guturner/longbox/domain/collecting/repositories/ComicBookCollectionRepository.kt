package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import kotlinx.coroutines.flow.Flow

interface ComicBookCollectionRepository {
    fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>>
    suspend fun refreshComicBookCollection(): Result<Unit>
    suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId): Result<Unit>
}
