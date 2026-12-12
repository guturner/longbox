package com.guturner.longbox.server.common

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Client-side pacing for an outside API's published limits (FEAT-45, from Metron's original). Every request
 * awaits a slot in each [Window]. A short window (a burst limit) makes callers wait; a long one (a daily or
 * hourly budget) makes [acquire] answer false at once, so a page never hangs for an hour and callers can
 * re-queue the work or fall back to another provider.
 */
open class RateLimiter(
    private val windows: List<Window>,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    /** At most [limit] requests in any [millis]; when full, wait for a slot if [waits], else refuse. */
    data class Window(
        val millis: Long,
        val limit: Int,
        val waits: Boolean,
    ) {
        init {
            require(millis > 0 && limit >= 0) { "A rate limit window needs a length and a limit" }
            require(limit > 0 || !waits) { "A window that waits must allow at least one request" }
        }
    }

    private val mutex = Mutex()
    private val sent = windows.map { ArrayDeque<Long>() }
    private var blockedUntil = 0L

    /** Returns false (without waiting) if a budget window is full; callers re-queue the work. */
    suspend fun acquire(): Boolean {
        while (true) {
            // Compute the wait under the lock, but sleep outside it so backOff() is never blocked.
            val wait = mutex.withLock {
                val now = nowMillis()
                windows.forEachIndexed { i, window -> sent[i].dropOlderThan(now - window.millis) }
                if (windows.indices.any { !windows[it].waits && sent[it].size >= windows[it].limit }) return false

                val waitForWindows = windows.indices
                    .filter { sent[it].size >= windows[it].limit }
                    .maxOfOrNull { sent[it].first() + windows[it].millis - now } ?: 0L
                val wait = maxOf(blockedUntil - now, waitForWindows)
                if (wait <= 0) {
                    sent.forEach { it.addLast(now) }
                    return true
                }
                wait
            }
            sleep(wait)
        }
    }

    /** The service asked us to slow down: hold every request for [retryAfterSeconds]. */
    suspend fun backOff(retryAfterSeconds: Long) = mutex.withLock {
        blockedUntil = maxOf(blockedUntil, nowMillis() + retryAfterSeconds * 1_000)
    }

    private fun ArrayDeque<Long>.dropOlderThan(cutoff: Long) {
        while (isNotEmpty() && first() <= cutoff) removeFirst()
    }

    companion object {
        const val SECOND = 1_000L
        const val MINUTE = 60 * SECOND
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }
}
