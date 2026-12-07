package com.guturner.longbox.domain.tagging.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import kotlinx.coroutines.flow.first

/**
 * Adds an arc to the user's list, or saves changes to one already on it ([id] set) (FEAT-33).
 * Refuses an invalid arc, a Metron arc already on the list, and a second arc of the user's own
 * with the same name.
 */
class SaveUserStoryArcUseCase(private val userStoryArcRepository: UserStoryArcRepository) {
    suspend operator fun invoke(
        draft: UserStoryArcDraft,
        id: UserStoryArcId? = null,
    ): Result<UserStoryArc> {
        draft.problem?.let { return Result.Failure(ApplicationError.InvalidInput(it)) }
        val arc = draft.trimmed()
        val others = userStoryArcRepository.observeArcs().first().filter { it.id != id }
        if (arc.catalogId != null) {
            others.firstOrNull { it.catalogId == arc.catalogId }?.let {
                return Result.Failure(ApplicationError.InvalidInput("${it.name} is already in your arcs."))
            }
        } else {
            others.firstOrNull { it.catalogId == null && it.name.equals(arc.name, ignoreCase = true) }?.let {
                return Result.Failure(ApplicationError.InvalidInput("You already have an arc called ${it.name}."))
            }
        }
        return if (id == null) userStoryArcRepository.createArc(arc) else userStoryArcRepository.updateArc(id, arc)
    }
}
