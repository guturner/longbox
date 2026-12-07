package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import kotlinx.coroutines.flow.first

/**
 * Attaches an arc from the user's list to comics, or detaches it when they all have it already
 * (FEAT-33), so one tap toggles it for one comic or a whole selection. Comics still waiting on this
 * device to reach the server are left out: the server doesn't know them yet.
 */
class ToggleUserStoryArcUseCase(
    private val userStoryArcRepository: UserStoryArcRepository,
    private val comicBookCollectionRepository: ComicBookCollectionRepository,
) {
    suspend operator fun invoke(
        arcId: UserStoryArcId,
        entryIds: Collection<ComicBookCollectionEntryId>,
    ): Result<Unit> {
        val entries = comicBookCollectionRepository.observeComicBookCollectionEntries().first().associateBy { it.id }
        val synced = entryIds.distinct().filter { entries[it]?.isQueuedOnDevice != true }
        if (synced.isEmpty()) return Result.Failure(ApplicationError.InvalidInput("Arcs can be attached once the comic has synced."))

        val attached = synced.filter { id -> entries[id]?.userStoryArcs.orEmpty().any { it.id == arcId } }.toSet()
        if (attached.size < synced.size) return userStoryArcRepository.attachArc(arcId, synced.filterNot { it in attached })
        return synced.map { userStoryArcRepository.detachArc(arcId, it) }.firstOrNull { it is Result.Failure } ?: Result.Success(Unit)
    }
}
