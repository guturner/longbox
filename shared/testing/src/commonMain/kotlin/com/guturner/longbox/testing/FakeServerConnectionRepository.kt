package com.guturner.longbox.testing

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.LongboxServer
import com.guturner.longbox.domain.session.entities.ServerAddress
import com.guturner.longbox.domain.session.entities.ServerConnection
import com.guturner.longbox.domain.session.repositories.ServerConnectionRepository
import kotlinx.coroutines.flow.MutableStateFlow

/** A device's chosen server, and the servers it could reach: [reachable] has each one's id by the address it answers at. */
class FakeServerConnectionRepository(
    connection: ServerConnection? = null,
    val reachable: MutableMap<String, String> = mutableMapOf(),
) : ServerConnectionRepository {
    override val connection = MutableStateFlow(connection)

    /** False once the device has forgotten what it had from the server before. */
    var hasLibrary = true
        private set

    override suspend fun findServer(address: ServerAddress): Result<LongboxServer> =
        reachable[address.url]?.let { Result.Success(LongboxServer(address, it)) } ?: Result.Failure(ApplicationError.Offline)

    override suspend fun connect(server: LongboxServer) {
        connection.value = ServerConnection(server.address, server.id)
    }

    override suspend fun startOverWith(server: LongboxServer) {
        hasLibrary = false
        connect(server)
    }
}
