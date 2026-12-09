package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.isFailedLookup
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.Result
import kotlinx.coroutines.flow.first

/**
 * Removes every scan the catalog couldn't find (FEAT-39's "Remove All"). Keeps going past a failed removal,
 * so one bad entry doesn't strand the rest; returns how many were removed, or the first error if none were.
 */
class RemoveFailedLookupsUseCase(private val comicBookCollectionRepository: ComicBookCollectionRepository) {
    suspend operator fun invoke(): Result<Int> {
        val failed = comicBookCollectionRepository.observeComicBookCollectionEntries().first().filter { it.isFailedLookup }
        val results = failed.map { comicBookCollectionRepository.removeComicBookCollectionEntry(it.id) }
        val removed = results.count { it is Result.Success }
        val firstError = results.filterIsInstance<Result.Failure>().firstOrNull()
        return if (removed == 0 && firstError != null) firstError else Result.Success(removed)
    }
}
