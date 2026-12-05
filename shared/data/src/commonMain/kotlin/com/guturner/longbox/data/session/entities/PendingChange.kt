package com.guturner.longbox.data.session.entities

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A change made while the server was unreachable, replayed in order once it is reachable. */
@Serializable
sealed interface PendingChange {
    val id: String
    val createdAtEpochMillis: Long

    @Serializable
    @SerialName("add_scan")
    data class QueueComicBookScan(
        override val id: String,
        override val createdAtEpochMillis: Long,
        @SerialName("code") val barcode: String,
        val addOn: String?,
        /** If set, the entry is moved to this container immediately after the scan is confirmed by the server. */
        val targetContainerId: String? = null,
    ) : PendingChange

    @Serializable
    @SerialName("remove_entry")
    data class RemoveComicBookCollectionEntry(
        override val id: String,
        override val createdAtEpochMillis: Long,
        val entryId: String,
    ) : PendingChange

    @Serializable
    @SerialName("create_container")
    data class CreateContainer(
        override val id: String,
        override val createdAtEpochMillis: Long,
        val name: String,
        val kind: String,
    ) : PendingChange

    @Serializable
    @SerialName("move_to_container")
    data class MoveToContainer(
        override val id: String,
        override val createdAtEpochMillis: Long,
        val entryId: String,
        val containerId: String,
    ) : PendingChange

    @Serializable
    @SerialName("remove_from_container")
    data class RemoveFromContainer(
        override val id: String,
        override val createdAtEpochMillis: Long,
        val entryId: String,
    ) : PendingChange
}
