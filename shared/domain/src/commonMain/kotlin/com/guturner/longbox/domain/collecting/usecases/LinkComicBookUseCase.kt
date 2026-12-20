package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result

/** Links a scan the catalog couldn't match to its comic by hand (FIX-93). */
class LinkComicBookUseCase(private val linkRepository: ComicBookCollectionLinkRepository) {
    suspend operator fun invoke(
        entryId: ComicBookCollectionEntryId,
        comicBookId: ComicBookId,
    ): Result<Unit> = linkRepository.linkComicBookCollectionEntry(entryId, comicBookId)
}
