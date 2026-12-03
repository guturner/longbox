package com.guturner.longbox.data.common.stores

import com.guturner.longbox.data.session.entities.StoredTokens

/**
 * Platform secure storage (OWASP MASVS-STORAGE): Android Keystore, Windows Credential Manager.
 * The web client never sees tokens; it relies on HttpOnly cookies, so it uses [CookieSession].
 */
interface TokenStore {
    suspend fun load(): StoredTokens?
    suspend fun save(tokens: StoredTokens)
    suspend fun clear()
}
