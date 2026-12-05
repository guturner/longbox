package com.guturner.longbox.domain.collecting.entities

data class ComicBookCover(
    val name: String, // "Cover A", "Cover B Jim Lee Variant", ...
    val imageUrl: String?,
    val upc: String?,
)
