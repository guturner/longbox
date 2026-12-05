package com.guturner.longbox.contract.crediting.dtos

import kotlinx.serialization.Serializable

@Serializable
data class ComicBookPublisherDto(
    val id: Long,
    val name: String,
)
