package com.guturner.longbox.domain.logging.entities

import com.guturner.longbox.domain.logging.constants.MAX_LOG_ENTRIES
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * AppLogger is a process-wide object, so these tests only look at entries they wrote themselves
 * (the newest ones) and put the clock back afterwards.
 */
class AppLoggerTest {

    @AfterTest
    fun tearDown() {
        AppLogger.nowMillis = { 0L }
    }

    @Test
    fun testEachLevelIsRecordedWithItsLetterAndTime() {
        // Given
        AppLogger.nowMillis = { 1_733_300_000_000L }

        // When
        AppLogger.debug("SCAN", "frame decoded")
        AppLogger.info("SYNC", "outbox drained")
        AppLogger.warn("SYNC", "server unreachable")
        AppLogger.error("AUTH", "refresh rejected")

        // Then
        assertEquals(
            listOf(
                AppLoggerEntry(1_733_300_000_000L, 'D', "SCAN", "frame decoded"),
                AppLoggerEntry(1_733_300_000_000L, 'I', "SYNC", "outbox drained"),
                AppLoggerEntry(1_733_300_000_000L, 'W', "SYNC", "server unreachable"),
                AppLoggerEntry(1_733_300_000_000L, 'E', "AUTH", "refresh rejected"),
            ),
            AppLogger.logEntryFlow.value.takeLast(4),
        )
    }

    @Test
    fun testKeepsOnlyTheNewestEntries() {
        // When: more entries than the buffer holds
        repeat(MAX_LOG_ENTRIES + 10) { AppLogger.info("TEST", "message $it") }

        // Then: memory stays bounded, and the oldest are the ones dropped
        val entries = AppLogger.logEntryFlow.value
        assertEquals(MAX_LOG_ENTRIES, entries.size)
        assertEquals("message 10", entries.first().message)
        assertEquals("message ${MAX_LOG_ENTRIES + 9}", entries.last().message)
    }
}
