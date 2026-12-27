package com.guturner.longbox.server.session.entities

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertNull

class GoogleApiIdentityVerifierTest {

    @Test
    fun testSomethingThatIsntAGoogleTokenIsNobody() = runTest {
        // Given
        val verifier = GoogleApiIdentityVerifier(listOf("android-client"))

        // When / Then: refused, and not an error that would answer 500
        listOf("", "not a token", "a.b.c").forEach { assertNull(verifier.verify(it), it) }
    }
}
