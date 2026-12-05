package com.guturner.longbox.contract.collecting.dtos

import kotlinx.serialization.Serializable

@Serializable
data class ComicBookSeriesDto(
    val id: Long,
    val name: String,
    val sortName: String,
    val volume: Int,
    val yearBegan: Int,
)
