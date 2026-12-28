package com.guturner.longbox.domain.session.entities

/** A Longbox server that answered (FIX-103). */
data class LongboxServer(
    val address: ServerAddress,
    /** Which server it is, whatever address it was reached at. */
    val id: String,
)

/** The server this device uses, as it remembers it. */
data class ServerConnection(
    val address: ServerAddress,
    /** Null when it's been in use since before servers had ids, or was set up without asking it. */
    val serverId: String?,
)
