package com.guturner.longbox.data.pulling.entities

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The device-only pull list kept under "pull-list-v1" before the pull list synced (FIX-70). It's read
 * once, sent to the server and deleted. Every field added since v1 has a default, so lists saved by
 * any older version still load (FIX-59).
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
