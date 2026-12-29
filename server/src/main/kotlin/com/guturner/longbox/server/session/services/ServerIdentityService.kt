package com.guturner.longbox.server.session.services

import com.guturner.longbox.server.session.ports.ServerIdentityStore

/** Tells an app which Longbox it has reached (FIX-103). */
class ServerIdentityService(private val store: ServerIdentityStore) {
    suspend fun serverId(): String = store.id().toString()
}
