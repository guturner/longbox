package com.guturner.longbox.server.collecting.clients.metron.entities

import com.guturner.longbox.server.common.RateLimiter
import kotlinx.coroutines.delay

/**
 * Client-side pacing for Metron's published throttles (20 requests/minute burst, 5,000/day sustained). Every
 * outbound request awaits a slot; once the day's budget is spent, [acquire] answers false. 429 responses push
 * the next slot out by the server's Retry-After value.
 */
class MetronRateLimiter(
    perMinute: Int,
    perDay: Int,
    nowMillis: () -> Long = System::currentTimeMillis,
    sleep: suspend (Long) -> Unit = { delay(it) },
) : RateLimiter(
    windows = listOf(Window(MINUTE, perMinute, waits = true), Window(DAY, perDay, waits = false)),
    nowMillis = nowMillis,
    sleep = sleep,
)
