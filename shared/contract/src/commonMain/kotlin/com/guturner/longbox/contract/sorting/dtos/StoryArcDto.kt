package com.guturner.longbox.contract.sorting.dtos

import kotlinx.serialization.Serializable

@Serializable
data class StoryArcDto(
    val id: Long,
    val name: String,
    val description: String? = null,
    val imageUrl: String? = null,
)

@Serializable
data class StoryArcRefDto(
    val id: Long,
    val name: String,
)
