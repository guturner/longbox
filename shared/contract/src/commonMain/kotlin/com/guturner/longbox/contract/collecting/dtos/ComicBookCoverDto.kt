package com.guturner.longbox.contract.collecting.dtos

import kotlinx.serialization.Serializable

@Serializable
data class ComicBookCoverDto(
    val name: String,
    val imageUrl: String? = null,
    val upc: String? = null
)

