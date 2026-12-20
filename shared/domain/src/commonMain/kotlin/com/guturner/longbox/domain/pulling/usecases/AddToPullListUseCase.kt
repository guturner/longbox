package com.guturner.longbox.domain.pulling.usecases

import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.repositories.PullListRepository

/** Follows a publisher or series; an entry with the same key is replaced (see [PullListEntry]). */
class AddToPullListUseCase(private val pullListRepository: PullListRepository) {
    suspend operator fun invoke(entry: PullListEntry) = pullListRepository.addToPullList(entry)
}
