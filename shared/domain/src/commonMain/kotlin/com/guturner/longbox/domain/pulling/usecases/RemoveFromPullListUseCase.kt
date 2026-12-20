package com.guturner.longbox.domain.pulling.usecases

import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.repositories.PullListRepository

/** Stops following a publisher or series. */
class RemoveFromPullListUseCase(private val pullListRepository: PullListRepository) {
    suspend operator fun invoke(entry: PullListEntry) = pullListRepository.removeFromPullList(entry)
}
