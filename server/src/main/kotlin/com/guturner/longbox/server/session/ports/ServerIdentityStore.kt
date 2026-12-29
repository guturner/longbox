package com.guturner.longbox.server.session.ports

import java.util.UUID

/** Which Longbox this is, whatever address it's reached at (FIX-103). */
fun interface ServerIdentityStore {
    /** The same id for as long as the database lives. */
    suspend fun id(): UUID
}
