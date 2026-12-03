package com.guturner.longbox.domain.session.repositories

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.SyncState
import kotlinx.coroutines.flow.StateFlow

interface SyncRepository {
    val state: StateFlow<SyncState>

    /** Probe the server; if reachable, replay the outbox in order and then replace the cache. */
    suspend fun syncNow(): Result<Unit>
}
