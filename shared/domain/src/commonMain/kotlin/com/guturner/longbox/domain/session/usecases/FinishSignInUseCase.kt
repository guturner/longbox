package com.guturner.longbox.domain.session.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SessionRepository

/** Signs in with the address the browser came back to, as [StartSignInUseCase] had it sent there (FIX-103). */
class FinishSignInUseCase(private val sessionRepository: SessionRepository) {
    suspend operator fun invoke(returnedTo: String): Result<Unit> = sessionRepository.finishSignIn(returnedTo)
}
