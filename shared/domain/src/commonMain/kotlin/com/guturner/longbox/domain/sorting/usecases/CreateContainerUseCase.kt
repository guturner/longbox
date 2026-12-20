package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Puts a new box or stack on the shelves; left blank, its name comes from the titles inside (FEAT-37). The server checks the name too. */
class CreateContainerUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(
        name: String,
        kind: ContainerKind,
    ): Result<Container> {
        Container.nameProblem(name)?.let { return Result.Failure(ApplicationError.InvalidInput(it)) }
        return containerRepository.createContainer(name, kind)
    }
}
