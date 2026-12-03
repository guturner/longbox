package com.guturner.longbox.presentation.sorting.states

import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.presentation.common.UiMessage

data class ContainerState(
    val containers: List<Container> = emptyList(),
    val slotMap: List<ContainerId?> = emptyList(),
    val containersById: Map<ContainerId, Container> = emptyMap(),
    val isLoading: Boolean = false,
    val message: UiMessage? = null,
) {
    val stacks: List<Container> get() = containers.filter { it.kind == ContainerKind.STACK }
    val shortBoxes: List<Container> get() = containers.filter { it.kind == ContainerKind.SHORT_BOX }
    val longBoxes: List<Container> get() = containers.filter { it.kind == ContainerKind.LONG_BOX }
}
