package com.guturner.longbox.domain.session.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SessionRepository

/** Signs in with an ID token from the platform's Google sign-in. */
class SignInWithGoogleUseCase(private val sessionRepository: SessionRepository) {
    suspend operator fun invoke(idToken: String): Result<Unit> = sessionRepository.signInWithGoogle(idToken)
}
