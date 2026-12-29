package com.guturner.longbox.server.session.services

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShortLivedTest {
    private val noon = Instant.parse("2026-12-28T12:00:00Z")

    @Test
    fun testAFloodOfSignInsPushesOutTheOldestRatherThanFillingMemory() {
        // Given
        val kept = ShortLived<String>(ttlSeconds = 60, capacity = 2)

        // When
        listOf("a", "b", "c").forEach { kept.put(it, "value of $it", noon) }

        // Then
        assertNull(kept.take("a", noon))
        assertEquals("value of b", kept.take("b", noon))
        assertEquals("value of c", kept.take("c", noon))
    }

    @Test
    fun testWhatExpiredMakesRoomFirst() {
        // Given
        val kept = ShortLived<String>(ttlSeconds = 60, capacity = 2)
        kept.put("old", "old", noon)
        kept.put("new", "new", noon.plusSeconds(50))

        // When
        kept.put("newest", "newest", noon.plusSeconds(60))

        // Then
        assertNull(kept.take("old", noon.plusSeconds(60)))
        assertEquals("new", kept.take("new", noon.plusSeconds(60)))
        assertEquals("newest", kept.take("newest", noon.plusSeconds(60)))
    }
}
