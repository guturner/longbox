package com.guturner.longbox.domain.tagging.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository

/** Saves the order the account's arcs list shows in (FIX-98). */
class SortUserStoryArcsUseCase(private val userStoryArcRepository: UserStoryArcRepository) {
    suspend operator fun invoke(sort: UserStoryArcSort): Result<Unit> = userStoryArcRepository.saveSort(sort)
}
