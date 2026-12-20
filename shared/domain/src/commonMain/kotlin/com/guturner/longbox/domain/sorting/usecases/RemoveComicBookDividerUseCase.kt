package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Takes a divider out of its box (FEAT-47); answers the box as it now stands. */
class RemoveComicBookDividerUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(
        containerId: ContainerId,
        dividerId: ComicBookDividerId,
    ): Result<Container> = containerRepository.removeDivider(containerId, dividerId)
}
