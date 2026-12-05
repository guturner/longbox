package com.guturner.longbox.data.pulling.entities

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Stored as JSON under "pull-list-v1". Every field added since v1 has a default, so lists saved by
 * older versions still load and newer fields are only written when set (FIX-59).
 */

@Serializable
data class StoredPullList(val entries: List<StoredPullListEntry> = emptyList())

@Serializable
sealed interface StoredPullListEntry {
    @Serializable
    @SerialName("publisher")
    data class Publisher(
        val name: String,
        val excludedSeries: List<StoredSeriesExclusion> = emptyList(),
    ) : StoredPullListEntry

    @Serializable
    @SerialName("series")
    data class Series(
        val id: Long,
        val name: String,
        val publisherName: String,
        val fromIssue: String? = null,
        val toIssue: String? = null,
    ) : StoredPullListEntry
}

@Serializable
data class StoredSeriesExclusion(
    val id: Long,
    val name: String,
)
