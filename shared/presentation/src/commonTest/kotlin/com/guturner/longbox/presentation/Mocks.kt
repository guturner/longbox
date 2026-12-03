package com.guturner.longbox.presentation

import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class MockComicBookCatalogRepository(private val comics: List<ComicBook>) : ComicBookCatalogRepository {
    override suspend fun findComicBookReleasesInRange(from: CalendarDate, to: CalendarDate) = Result.Success(comics)
    override suspend fun findComicBookById(id: ComicBookId) = Result.Success(comics.first { it.id == id })
    override suspend fun findComicBookCreatorById(id: ComicBookCreatorId) = error("not needed")
    override suspend fun findStoryArcById(id: StoryArcId) = error("not needed")
}

class MockComicBookCollectionRepository : ComicBookCollectionRepository {
    override fun observeComicBookCollectionEntries(): Flow<List<ComicBookCollectionEntry>> = MutableStateFlow(emptyList<ComicBookCollectionEntry>())
    override suspend fun refreshComicBookCollection() = Result.Success(Unit)
    override suspend fun queueComicBookScan(barcode: ComicBookBarcode, targetContainerId: ContainerId?) = error("not needed")
    override suspend fun removeComicBookCollectionEntry(id: ComicBookCollectionEntryId) = Result.Success(Unit)
}
