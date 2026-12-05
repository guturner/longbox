package com.guturner.longbox.data.sorting.entities

import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import kotlinx.serialization.Serializable

/** The last container list the server returned. */
@Serializable
data class CachedContainers(
    val containers: List<ContainerDto>,
    val syncedAtEpochMillis: Long,
)
