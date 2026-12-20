package com.guturner.longbox.domain.session.usecases

import com.guturner.longbox.domain.session.repositories.SessionRepository

class SignOutUseCase(private val sessionRepository: SessionRepository) {
    suspend operator fun invoke() = sessionRepository.signOut()
}
