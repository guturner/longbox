package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Takes a container off the shelves; its comics stay in the collection, unsorted. */
class DeleteContainerUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(id: ContainerId): Result<Unit> = containerRepository.deleteContainer(id)
}
