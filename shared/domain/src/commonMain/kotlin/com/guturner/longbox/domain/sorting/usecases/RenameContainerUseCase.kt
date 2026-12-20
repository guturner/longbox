package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Renames a container; cleared, it names itself from the titles inside again (FEAT-37). The server checks the name too. */
class RenameContainerUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(
        id: ContainerId,
        newName: String,
    ): Result<Container> {
        Container.nameProblem(newName)?.let { return Result.Failure(ApplicationError.InvalidInput(it)) }
        return containerRepository.renameContainer(id, newName)
    }
}
