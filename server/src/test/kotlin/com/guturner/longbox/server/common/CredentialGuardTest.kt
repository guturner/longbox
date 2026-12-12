package com.guturner.longbox.server.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CredentialGuardTest {

    @Test
    fun testOpenUntilRejected() {
        // Given
        val guard = CredentialGuard("ComicVine")

        // Then
        assertNull(guard.reason)
    }

    @Test
    fun testTheFirstReasonSticks() {
        // Given
        val guard = CredentialGuard("ComicVine")

        // When
        guard.reject("the API key was refused")
        guard.reject("something later")

        // Then
        assertEquals("the API key was refused", guard.reason)
    }
}
