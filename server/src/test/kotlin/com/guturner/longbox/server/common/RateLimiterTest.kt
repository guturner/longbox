package com.guturner.longbox.server.common

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RateLimiterTest {

    private var clock = 0L
    private val sleeps = mutableListOf<Long>()

    private fun limiter(vararg windows: RateLimiter.Window) = RateLimiter(
        windows.toList(),
        nowMillis = { clock },
        sleep = {
            sleeps += it
            clock += it
        },
    )

    @Test
    fun testWaitsForAPaceWindow() = runTest {
        // Given: one request every 1.5 seconds, as ComicVine is paced
        val limiter = limiter(RateLimiter.Window(1_500, 1, waits = true))

        // When
        repeat(3) { assertTrue(limiter.acquire()) }

        // Then
        assertEquals(listOf(1_500L, 1_500L), sleeps)
    }

    @Test
    fun testRefusesAtOnceWhenABudgetWindowIsSpent() = runTest {
        // Given: two an hour, and a pace
        val limiter = limiter(RateLimiter.Window(RateLimiter.HOUR, 2, waits = false), RateLimiter.Window(1_000, 1, waits = true))

        // When
        val answers = List(3) { limiter.acquire() }

        // Then: the third is refused without waiting for the hour
        assertEquals(listOf(true, true, false), answers)
        assertEquals(listOf(1_000L), sleeps)
    }

    @Test
    fun testABudgetRefillsAsRequestsAgeOut() = runTest {
        // Given
        val limiter = limiter(RateLimiter.Window(RateLimiter.HOUR, 1, waits = false))
        assertTrue(limiter.acquire())
        assertFalse(limiter.acquire())

        // When
        clock += RateLimiter.HOUR

        // Then
        assertTrue(limiter.acquire())
    }

    @Test
    fun testWaitsForTheLongestFullWindow() = runTest {
        // Given: 1 a second and 2 a minute, both waiting
        val limiter = limiter(RateLimiter.Window(1_000, 1, waits = true), RateLimiter.Window(RateLimiter.MINUTE, 2, waits = true))

        // When
        repeat(3) { limiter.acquire() }

        // Then: the third waits for the minute, not just the second
        assertEquals(listOf(1_000L, 59_000L), sleeps)
    }

    @Test
    fun testHonoursABackOff() = runTest {
        // Given
        val limiter = limiter(RateLimiter.Window(RateLimiter.MINUTE, 100, waits = true))

        // When
        limiter.backOff(retryAfterSeconds = 30)
        limiter.acquire()

        // Then
        assertEquals(listOf(30_000L), sleeps)
    }

    @Test
    fun testAWindowNeedsALengthAndALimit() {
        assertFailsWith<IllegalArgumentException> { RateLimiter.Window(0, 1, waits = true) }
        assertFailsWith<IllegalArgumentException> { RateLimiter.Window(1_000, -1, waits = false) }
        assertFailsWith<IllegalArgumentException> { RateLimiter.Window(1_000, 0, waits = true) }
    }

    @Test
    fun testABudgetOfNoneRefusesEverything() = runTest {
        // Given: as Metron's limiter is set when the day's budget is none
        val limiter = limiter(RateLimiter.Window(RateLimiter.DAY, 0, waits = false), RateLimiter.Window(RateLimiter.MINUTE, 10, waits = true))

        // When / Then
        assertFalse(limiter.acquire())
        assertTrue(sleeps.isEmpty())
    }
}
