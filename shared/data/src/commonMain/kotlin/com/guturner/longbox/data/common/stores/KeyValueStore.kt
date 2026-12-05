package com.guturner.longbox.data.common.stores

/**
 * Durable on-device storage, implemented per platform (Android app-private files, a file under
 * %LOCALAPPDATA% on Windows, localStorage on web). Writes must be atomic (write-then-rename).
 */
interface KeyValueStore {
    suspend fun read(key: String): String?
    suspend fun write(
        key: String,
        value: String,
    )
    suspend fun delete(key: String)
}
