package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator

/** Read-only source of truth for comic book metadata. */
interface ComicBookCatalogRepository {
    suspend fun findComicBookById(id: ComicBookId): Result<ComicBook>
    suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator>
    suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc>

    /**
     * Comics released between [from] and [to] by any of [publisherNames]. An empty set asks
     * for the catalog's default publishers.
     */
    suspend fun findComicBookReleasesInRange(
        from: CalendarDate,
        to: CalendarDate,
        publisherNames: Set<String> = emptySet(),
    ): Result<List<ComicBook>>
}
