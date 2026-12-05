package com.guturner.longbox.data.common.stores

/** Used in tests and as a fallback when a platform has no persistent storage. */
class InMemoryKeyValueStore : KeyValueStore {
    private val map = mutableMapOf<String, String>()
    override suspend fun read(key: String) = map[key]
    override suspend fun write(
        key: String,
        value: String,
    ) {
        map[key] = value
    }
    override suspend fun delete(key: String) {
        map.remove(key)
    }
}
