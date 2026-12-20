package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result

/** Undoes a link made by hand (FIX-93): the scan is looked up in the catalog again. */
class UnlinkComicBookUseCase(private val linkRepository: ComicBookCollectionLinkRepository) {
    suspend operator fun invoke(entryId: ComicBookCollectionEntryId): Result<Unit> = linkRepository.unlinkComicBookCollectionEntry(entryId)
}
