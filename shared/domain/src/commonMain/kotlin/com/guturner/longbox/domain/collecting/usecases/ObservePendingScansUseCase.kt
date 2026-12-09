package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.PendingScanSummary
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Emits the [PendingScanSummary] of the collection each time it changes (FEAT-39). */
class ObservePendingScansUseCase(private val comicBookCollectionRepository: ComicBookCollectionRepository) {
    operator fun invoke(): Flow<PendingScanSummary> = comicBookCollectionRepository.observeComicBookCollectionEntries()
        .map(PendingScanSummary::of)
        .distinctUntilChanged()
}
