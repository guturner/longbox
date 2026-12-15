package com.guturner.longbox.domain.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CharacterIdTest {

    @Test
    fun testMetronIsTheDefaultSource() {
        // Then (FEAT-49)
        assertEquals(IntegrationId.METRON, CharacterId(1).source)
        assertNull(CharacterId(1).sourceName)
    }

    @Test
    fun testOtherSourcesTravelByName() {
        // Then
        assertEquals("comicvine", CharacterId(1699, IntegrationId.COMICVINE).sourceName)
        assertEquals(CharacterId(1699, IntegrationId.COMICVINE), CharacterId.of(1699, "comicvine"))
    }

    @Test
    fun testAMissingOrUnknownSourceIsMetron() {
        // Then
        assertEquals(CharacterId(5), CharacterId.of(5, null))
        assertEquals(CharacterId(5), CharacterId.of(5, "???"))
    }
}
