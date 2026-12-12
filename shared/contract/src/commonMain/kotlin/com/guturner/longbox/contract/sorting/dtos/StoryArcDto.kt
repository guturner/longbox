package com.guturner.longbox.contract.sorting.dtos

import kotlinx.serialization.Serializable

@Serializable
data class StoryArcDto(
    val id: Long,
    val name: String,
    val description: String? = null,
    val imageUrl: String? = null,
    /** The catalog [id] belongs to (FEAT-45); missing means Metron, as before. */
    val source: String? = null,
)

@Serializable
data class StoryArcRefDto(
    val id: Long,
    val name: String,
    /** The catalog [id] belongs to (FEAT-45); missing means Metron, as before. */
    val source: String? = null,
)
