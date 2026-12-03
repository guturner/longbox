package com.guturner.longbox.data.pulling.entities

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class StoredPullList(
    val entries: List<StoredPullListEntry> = emptyList()
)

@Serializable
sealed interface StoredPullListEntry {
    @Serializable @SerialName("publisher") data class Publisher(
        val name: String
    ) : StoredPullListEntry

    @Serializable @SerialName("series") data class Series(
        val id: Long,
        val name: String,
        val publisherName: String
    ) : StoredPullListEntry
}
