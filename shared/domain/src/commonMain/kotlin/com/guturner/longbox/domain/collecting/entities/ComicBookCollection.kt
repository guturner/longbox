package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionFacets

data class ComicBookCollection(
    val entries: List<ComicBookCollectionEntry>,
    /** Facets come from the whole collection, so the filter menus don't shrink as you filter. */
    val facets: ComicBookCollectionFacets,
    val totalInCollection: Int,
)
