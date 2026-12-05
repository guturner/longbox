package com.guturner.longbox.server.session.entities

import java.util.UUID

/** Someone allowed to sign in to this server. */
data class AppUser(
    val id: UUID,
    val email: String,
    val displayName: String?,
)
