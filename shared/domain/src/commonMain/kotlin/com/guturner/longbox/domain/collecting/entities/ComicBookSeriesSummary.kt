package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher

/** A series as it appears in catalog search results; lighter than a full [ComicBookSeries]. */
data class ComicBookSeriesSummary(
    val id: ComicBookSeriesId,
    val displayName: String,
    val publisher: ComicBookPublisher,
    val yearBegan: Int? = null,
    val issueCount: Int? = null,
)
