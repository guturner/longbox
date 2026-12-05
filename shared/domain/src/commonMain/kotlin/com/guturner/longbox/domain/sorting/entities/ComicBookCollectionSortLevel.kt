package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField

data class ComicBookCollectionSortLevel(
    val field: ComicBookCollectionSortField,
    val ascending: Boolean = true,
)
