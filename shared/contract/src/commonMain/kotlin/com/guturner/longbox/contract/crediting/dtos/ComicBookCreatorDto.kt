package com.guturner.longbox.contract.crediting.dtos

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ComicBookCreatorDto(
    val id: Long,
    val name: String,
    val bio: String? = null,
    val imageUrl: String? = null,
    @SerialName("birth") val birthDate: String? = null,
    @SerialName("death") val deathDate: String? = null,
)

@Serializable
data class ComicBookCreatorRefDto(
    val id: Long,
    val name: String,
)

@Serializable
data class ComicBookCreatorCreditDto(
    @SerialName("creator") val comicBookCreator: ComicBookCreatorRefDto,
    val roles: List<String>,
)
