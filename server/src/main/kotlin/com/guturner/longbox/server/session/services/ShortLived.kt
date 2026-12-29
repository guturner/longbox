package com.guturner.longbox.server.session.services

import java.time.Instant

/**
 * Things kept in memory for [ttlSeconds] and handed out once. Anyone can start a sign-in, so there's room for only
 * [capacity] of them: past that, the oldest is forgotten.
 */
internal class ShortLived<T : Any>(
    private val ttlSeconds: Long,
    private val capacity: Int = 1_000,
) {
    private data class Kept<T>(
        val value: T,
        val expiresAt: Instant,
    )

    /** Oldest first, as they were added. */
    private val kept = LinkedHashMap<String, Kept<T>>()

    @Synchronized
    fun put(
        key: String,
        value: T,
        at: Instant,
    ) {
        kept.values.removeIf { !it.expiresAt.isAfter(at) }
        if (kept.size >= capacity) kept.remove(kept.keys.first())
        kept[key] = Kept(value, at.plusSeconds(ttlSeconds))
    }

    @Synchronized
    fun take(
        key: String,
        at: Instant,
    ): T? = kept.remove(key)?.takeIf { it.expiresAt.isAfter(at) }?.value
}
