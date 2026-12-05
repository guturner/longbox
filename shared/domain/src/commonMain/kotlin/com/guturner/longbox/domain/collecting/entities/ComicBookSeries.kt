package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.common.ComicBookSeriesId

data class ComicBookSeries(
    val id: ComicBookSeriesId,
    val name: String,
    val sortName: String,
    val volume: Int,
    val yearBegan: Int,
) {
    /** "Batman (2016)" — how collectors disambiguate relaunches. */
    val displayName: String get() = "$name ($yearBegan)"
}
