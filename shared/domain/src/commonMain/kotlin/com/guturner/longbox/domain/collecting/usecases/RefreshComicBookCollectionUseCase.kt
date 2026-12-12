package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository

/**
 * Fetches the collection again. The server adds the catalog arcs of the user's comics to their arcs list as it
 * answers (FEAT-46), so the list is fetched again after it when [userStoryArcRepository] is given; a failure there
 * doesn't fail the refresh, since the comics did arrive.
 */
class RefreshComicBookCollectionUseCase(
    private val comicBookCollectionRepository: ComicBookCollectionRepository,
    private val userStoryArcRepository: UserStoryArcRepository? = null,
) {
    suspend operator fun invoke(): Result<Unit> {
        val refreshed = comicBookCollectionRepository.refreshComicBookCollection()
        if (refreshed is Result.Success) userStoryArcRepository?.refreshArcs()
        return refreshed
    }
}
