package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository

/** Saves where each container sits on the shelves, for every device on the account; see [ShelfLayout]. */
class ArrangeShelvesUseCase(private val containerRepository: ContainerRepository) {
    /** [slotMap]: one container id per slot, row by row; null is an empty slot. */
    suspend operator fun invoke(slotMap: List<String?>) = containerRepository.updateContainerSlotMap(slotMap)
}
