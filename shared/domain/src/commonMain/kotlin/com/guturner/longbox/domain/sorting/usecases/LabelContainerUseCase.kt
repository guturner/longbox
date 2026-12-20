package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Saves the label printed for a container; null takes it off. */
class LabelContainerUseCase(private val containerRepository: ContainerRepository) {
    suspend operator fun invoke(
        id: ContainerId,
        label: ContainerLabel?,
    ): Result<Container> = containerRepository.updateContainerLabel(id, label)
}
