package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind

data class Container(
    val id: ContainerId,
    val name: String,
    val kind: ContainerKind,
    val entryCount: Int,
    val createdAtEpochMillis: Long,
    val label: ContainerLabel? = null,
    val sortOrder: Int = 0,
)
