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
    /** Of [pendingChanges], those held until they're resumed (FEAT-52). */
    val pausedChanges: Int = 0,
    /** Nothing is sent or fetched until syncing is resumed (FEAT-52). */
    val isPaused: Boolean = false,
)
