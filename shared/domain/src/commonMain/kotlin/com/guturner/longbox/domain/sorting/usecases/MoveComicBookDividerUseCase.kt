package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Moves a divider to [position] among everything in its box (FEAT-47); answers the box as it now stands. */
class MoveComicBookDividerUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(
        containerId: ContainerId,
        dividerId: ComicBookDividerId,
        position: Int,
    ): Result<Container> = containerRepository.moveDivider(containerId, dividerId, position.coerceAtLeast(0))
}
