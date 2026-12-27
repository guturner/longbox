package com.guturner.longbox.domain.logging.entities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppLoggerEntryTest {
    private val entry = AppLoggerEntry(
        0,
        'W',
        "API",
        "GET /api/v1/containers → 429 in 12 ms",
        fields = mapOf("requestId" to "abc-123", "status" to "429"),
        apiCall = LoggedApiCall("abc-123", "GET", "https://nas.example/api/v1/containers", 12, responseBody = LoggedBody("busy")),
    )

    @Test
    fun testItIsFoundByAnythingItsLineAndDetailsSay() {
        listOf("", "  ", "containers", "[api]", "warn", "status=429", "ABC-123", "nas.example", " 429 ").forEach { assertTrue(entry.contains(it), it) }
        listOf("error", "status=200", "busy").forEach { assertFalse(entry.contains(it), it) }
    }

    @Test
    fun testLevelsHaveTheirFullNames() {
        assertEquals(listOf("DEBUG", "INFO", "WARN", "ERROR"), "DIWE".map { entry.copy(logLevel = it).levelName })
    }
}
