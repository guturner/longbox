package com.guturner.longbox.domain.session.repositories

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.LongboxServer
import com.guturner.longbox.domain.session.entities.ServerAddress
import com.guturner.longbox.domain.session.entities.ServerConnection
import kotlinx.coroutines.flow.StateFlow

/** Which server this device uses (FIX-103). */
interface ServerConnectionRepository {
    /** Null until one is chosen. */
    val connection: StateFlow<ServerConnection?>

    /** Asks whatever is at [address] whether it's a Longbox server. Sends it nothing of the user's. */
    suspend fun findServer(address: ServerAddress): Result<LongboxServer>

    /** Uses [server] from now on, keeping the session, the offline library and what hasn't synced. */
    suspend fun connect(server: LongboxServer)

    /** Uses [server] from now on, first forgetting everything this device holds from the one before. */
    suspend fun startOverWith(server: LongboxServer)
}
