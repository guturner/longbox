package com.guturner.longbox.contract.scanning.dtos

import kotlinx.serialization.Serializable

/**
 * [clientMutationId] is generated on the device when the scan is queued. Replaying the offline
 * outbox after a dropped connection re-sends it, and the server returns the existing entry
 * instead of adding a duplicate (idempotent POST).
 */
@Serializable
data class ScanRequest(
    val code: String,
    val addOn: String? = null,
    val clientMutationId: String? = null,
    val scannedAtEpochMillis: Long? = null,
    /** If set, the server assigns the entry to this container atomically in the same transaction. */
    val targetContainerId: String? = null,
)
