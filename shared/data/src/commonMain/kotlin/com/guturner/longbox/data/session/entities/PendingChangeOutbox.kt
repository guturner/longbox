package com.guturner.longbox.data.session.entities

import kotlinx.serialization.Serializable

@Serializable
data class PendingChangeOutbox(
    val changes: List<PendingChange> = emptyList(),
    /** Changes held until they're resumed (FEAT-52). Kept with them, so they're still held after a restart. */
    val pausedIds: Set<String> = emptySet(),
    /** All syncing is held until it's resumed (FEAT-52). */
    val isSyncPaused: Boolean = false,
) {
    /** The changes to send, oldest first. */
    val sendable: List<PendingChange> get() = if (isSyncPaused) emptyList() else changes.filterNot { it.id in pausedIds }
}
