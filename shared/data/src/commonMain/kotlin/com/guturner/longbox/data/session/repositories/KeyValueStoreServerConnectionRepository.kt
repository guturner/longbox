package com.guturner.longbox.data.session.repositories

import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.data.common.stores.TokenStore
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.session.entities.LongboxServer
import com.guturner.longbox.domain.session.entities.ServerAddress
import com.guturner.longbox.domain.session.entities.ServerConnection
import com.guturner.longbox.domain.session.repositories.ServerConnectionRepository
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The server this device uses, kept on the device (FIX-103). */
class KeyValueStoreServerConnectionRepository(
    private val engine: HttpClientEngine,
    private val store: KeyValueStore,
    private val tokens: TokenStore,
    /** Stops whatever still works with the server before, so that it can't write back what's being forgotten. */
    private val stopUsingServer: suspend () -> Unit = {},
) : ServerConnectionRepository {
    private val current = MutableStateFlow<ServerConnection?>(null)
    override val connection: StateFlow<ServerConnection?> = current.asStateFlow()

    /** Reads what was saved. A device with nothing saved uses [preset], if there is one, without asking it anything. */
    suspend fun load(preset: String?) {
        val saved = store.read(LocalStoreKeys.SERVER_CONNECTION)?.let { runCatching { Json.decodeFromString(SavedConnection.serializer(), it) }.getOrNull() }
        val address = (ServerAddress.parse(saved?.url ?: preset.orEmpty()) as? Result.Success)?.value ?: return
        val loaded = ServerConnection(address, saved?.serverId)
        if (saved == null) save(loaded) else current.value = loaded
    }

    override suspend fun findServer(address: ServerAddress): Result<LongboxServer> {
        // Its own client with no session, as this may not be the server the session is for.
        val info = LongboxApiClient(engine, address.url, SessionTransport.CookieSession).serverInfo()
        return when (info) {
            is Result.Success -> Result.Success(LongboxServer(address, info.value.serverId))
            is Result.Failure -> Result.Failure(if (info.error == ApplicationError.NotFound) ApplicationError.InvalidInput(NOT_LONGBOX) else info.error)
        }
    }

    override suspend fun connect(server: LongboxServer) {
        save(ServerConnection(server.address, server.id))
    }

    override suspend fun startOverWith(server: LongboxServer) {
        stopUsingServer()
        tokens.clear()
        LocalStoreKeys.OF_THE_SERVER.forEach { store.delete(it) }
        AppLogger.info("Session", "Moved to a different server, and forgot the last one's library")
        connect(server)
    }

    private suspend fun save(connection: ServerConnection) {
        store.write(
            LocalStoreKeys.SERVER_CONNECTION,
            Json.encodeToString(SavedConnection.serializer(), SavedConnection(connection.address.url, connection.serverId)),
        )
        current.value = connection
    }

    @Serializable
    private data class SavedConnection(
        val url: String,
        val serverId: String? = null,
    )

    private companion object {
        const val NOT_LONGBOX = "Something answered there, but not a Longbox server this version can use. If it is Longbox, update the server first."
    }
}
