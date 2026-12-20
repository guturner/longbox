package com.guturner.longbox.domain.tagging.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository

/** Takes an arc off the account's list, and off every comic it was attached to (FEAT-33). */
class DeleteUserStoryArcUseCase(private val userStoryArcRepository: UserStoryArcRepository) {
    suspend operator fun invoke(id: UserStoryArcId): Result<Unit> = userStoryArcRepository.deleteArc(id)
}
