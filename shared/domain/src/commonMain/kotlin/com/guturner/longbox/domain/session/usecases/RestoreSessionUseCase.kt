package com.guturner.longbox.domain.session.usecases

import com.guturner.longbox.domain.session.repositories.SessionRepository

/** Picks up the saved session at launch; true when it's still signed in. */
class RestoreSessionUseCase(private val sessionRepository: SessionRepository) {
    suspend operator fun invoke(): Boolean = sessionRepository.restoreSession()
}
