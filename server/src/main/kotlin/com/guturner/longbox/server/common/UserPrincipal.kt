package com.guturner.longbox.server.common

import java.util.UUID

const val SESSION_AUTH = "session"

data class UserPrincipal(val userId: UUID)
