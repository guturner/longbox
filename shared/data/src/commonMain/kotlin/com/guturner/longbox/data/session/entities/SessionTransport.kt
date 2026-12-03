package com.guturner.longbox.data.session.entities

import com.guturner.longbox.data.common.stores.TokenStore

/** How this client authenticates to the server. */
sealed interface SessionTransport {
    data class Bearer(val store: TokenStore) : SessionTransport
    data object CookieSession : SessionTransport
}
