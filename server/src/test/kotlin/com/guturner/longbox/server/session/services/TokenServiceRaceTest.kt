package com.guturner.longbox.server.session.services

import com.guturner.longbox.server.MockGoogleIdentityVerifier
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.session.entities.VerifiedGoogleUser
import com.guturner.longbox.server.session.persistence.JdbcAuthStore
import com.guturner.longbox.server.session.ports.AuthStore
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Sign-out racing a refresh, on the real store: the apps refresh in the background, so a refresh can be between
 * using its old token and saving the new ones when the user signs out. Found by the end-to-end tests (one run in three).
 */
class TokenServiceRaceTest {
    private val google = MockGoogleIdentityVerifier().apply {
        identities["google-id-token"] = VerifiedGoogleUser("google-sub-guy", "guy@example.com", "Guy")
    }
    private val config = AuthConfig(googleClientIds = listOf("android-client"), allowedEmails = listOf("guy@example.com"))

    @Test
    fun testASignOutDuringARefreshEndsTheRefreshedSessionToo() = runBlocking {
        // Given: a store where a sign-out lands just after the refresh has used its token, before it saves new ones
        val jdbc = JdbcAuthStore(TestDatabase.clean())
        var signOut: (suspend () -> Unit)? = null
        val store = object : AuthStore by jdbc {
            override suspend fun markUsed(
                hash: ByteArray,
                now: Instant,
            ) = jdbc.markUsed(hash, now).also { signOut?.invoke() }
        }
        val service = TokenService(store, google, config)
        val session = assertIs<SignInResult.Success>(service.signInWithGoogle("google-id-token")).tokens
        signOut = { service.signOut(session.accessToken) }

        // When
        val refreshed = assertNotNull(service.refresh(session.refreshToken))

        // Then: none of the refreshed tokens works
        assertNull(service.authenticate(refreshed.accessToken))
        assertNull(service.refresh(refreshed.refreshToken))
    }
}
