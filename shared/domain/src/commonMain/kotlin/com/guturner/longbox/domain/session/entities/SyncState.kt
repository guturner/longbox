package com.guturner.longbox.domain.session.entities

/**
 * Offline-first sync. The home server is only reachable on the home network (or VPN); while
 * roaming, changes wait in a durable on-device outbox and the last synced library is served
 * from cache.
 */
data class SyncState(
    val isServerReachable: Boolean,
    val pendingChanges: Int,
    val lastSyncedAtEpochMillis: Long?,
    val isSyncing: Boolean = false,
)
