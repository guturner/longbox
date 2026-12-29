package com.guturner.longbox.domain.session.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SessionRepository

/** The page to open in a browser to sign in, which sends the browser back to `returnTo` afterwards (FIX-103). */
class StartSignInUseCase(private val sessionRepository: SessionRepository) {
    suspend operator fun invoke(returnTo: String): Result<String> = sessionRepository.startSignIn(returnTo)
}
