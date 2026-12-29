package com.guturner.longbox.domain.session.usecases

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.LongboxServer
import com.guturner.longbox.domain.session.entities.ServerAddress
import com.guturner.longbox.domain.session.entities.ServerConnection
import com.guturner.longbox.domain.session.repositories.ServerConnectionRepository
import com.guturner.longbox.domain.session.results.ServerConnectionResult

/**
 * Points this device at a server (FIX-103). The same server at a new address, such as over Tailscale, keeps everything.
 * A different one must never be sent the last one's session, or the changes waiting for it, so that means starting over,
 * and only once the user has said so.
 */
class ConnectToServerUseCase(private val servers: ServerConnectionRepository) {
    suspend operator fun invoke(
        typed: String,
        startOver: Boolean = false,
    ): ServerConnectionResult {
        val address = when (val parsed = ServerAddress.parse(typed)) {
            is Result.Failure -> return ServerConnectionResult.Failed(parsed.error)
            is Result.Success -> parsed.value
        }
        val server = when (val found = servers.findServer(address)) {
            is Result.Failure -> return ServerConnectionResult.Failed(found.error)
            is Result.Success -> found.value
        }
        val current = servers.connection.value
        when {
            current == null || current.isTo(server) -> servers.connect(server)
            startOver -> servers.startOverWith(server)
            else -> return ServerConnectionResult.DifferentServer
        }
        return ServerConnectionResult.Connected
    }

    private suspend fun ServerConnection.isTo(server: LongboxServer): Boolean {
        if (serverId == null && address == server.address) return true
        val id = serverId ?: (servers.findServer(address) as? Result.Success)?.value?.id
        return id == server.id
    }
}
