package com.guturner.longbox.server.session.services

import com.guturner.longbox.server.MockAuthStore
import com.guturner.longbox.server.MockGoogleIdentityVerifier
import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.session.entities.VerifiedGoogleUser
import com.guturner.longbox.server.session.persistence.TokenKind
import kotlinx.coroutines.test.runTest
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TokenServiceTest {

    private var now = Instant.parse("2026-12-04T12:00:00Z")

    private val store = MockAuthStore()
    private val google = MockGoogleIdentityVerifier().apply {
        identities[GUY_ID_TOKEN] = VerifiedGoogleUser("google-sub-guy", "guy@example.com", "Guy")
        identities[STRANGER_ID_TOKEN] = VerifiedGoogleUser("google-sub-stranger", "stranger@example.com", "Stranger")
    }
    private val config = AuthConfig(googleClientIds = listOf("android-client"), allowedEmails = listOf("guy@example.com"))
    private val service = TokenService(store, google, config, now = { now })

    private suspend fun signIn(): SignInResult.Success = assertIs(service.signInWithGoogle(GUY_ID_TOKEN))

    private fun sha256(token: String) = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))

    @Test
    fun testSignInIssuesAccessAndRefreshTokens() = runTest {
        // When
        val result = signIn()

        // Then
        assertEquals("guy@example.com", result.user.email)
        assertEquals("Guy", result.user.displayName)
        assertEquals(15 * 60L, result.tokens.accessExpiresInSeconds)
        assertEquals(60L * 60 * 24 * 60, result.tokens.refreshExpiresInSeconds)
        assertNotEquals(result.tokens.accessToken, result.tokens.refreshToken)
    }

    @Test
    fun testTokensAreRandomAndUrlSafe() = runTest {
        // When
        val first = signIn().tokens
        val second = signIn().tokens

        // Then: 256 random bits each, base64url without padding — safe in a header or cookie
        for (token in listOf(first.accessToken, first.refreshToken, second.accessToken, second.refreshToken)) {
            assertEquals(43, token.length)
            assertTrue(token.all { it.isLetterOrDigit() || it == '-' || it == '_' }, "\"$token\" must be base64url")
        }
        assertEquals(4, setOf(first.accessToken, first.refreshToken, second.accessToken, second.refreshToken).size)
    }

    @Test
    fun testOnlyTokenHashesAreStored() = runTest {
        // When
        val tokens = signIn().tokens

        // Then: a database leak doesn't hand out working tokens
        val access = assertNotNull(store.tokenFor(sha256(tokens.accessToken)))
        val refresh = assertNotNull(store.tokenFor(sha256(tokens.refreshToken)))
        assertEquals(TokenKind.ACCESS, access.kind)
        assertEquals(TokenKind.REFRESH, refresh.kind)
        assertEquals(now.plusSeconds(15 * 60), access.expiresAt)
        assertEquals(now.plus(Duration.ofDays(60)), refresh.expiresAt)
        assertEquals(access.familyId, refresh.familyId)
        assertTrue(store.tokens.keys.none { it == tokens.accessToken || it == tokens.refreshToken })
    }

    @Test
    fun testEachSignInStartsANewSessionFamily() = runTest {
        // When: signed in on the phone, then on the desktop
        val phone = signIn().tokens
        val desktop = signIn().tokens

        // Then: separate families, so signing out one device can't end the other's session
        assertNotEquals(
            store.tokenFor(sha256(phone.accessToken))?.familyId,
            store.tokenFor(sha256(desktop.accessToken))?.familyId,
        )
    }

    @Test
    fun testSignInAgainUpdatesTheSameUser() = runTest {
        // Given
        val first = signIn().user
        google.identities[GUY_ID_TOKEN] = VerifiedGoogleUser("google-sub-guy", "guy@example.com", "Guy Turner")

        // When
        val second = signIn().user

        // Then: keyed on Google's subject, not a new account each time
        assertEquals(first.id, second.id)
        assertEquals("Guy Turner", second.displayName)
    }

    @Test
    fun testInvalidGoogleTokenIsRejected() = runTest {
        // When
        val result = service.signInWithGoogle("forged-id-token")

        // Then
        assertEquals(SignInResult.InvalidToken, result)
        assertTrue(store.users.isEmpty())
        assertTrue(store.tokens.isEmpty())
    }

    @Test
    fun testAccountNotOnAllowListIsRejected() = runTest {
        // When: a real Google account, but not this server's owner
        val result = service.signInWithGoogle(STRANGER_ID_TOKEN)

        // Then: no user row and no tokens
        assertEquals(SignInResult.NotAllowed, result)
        assertTrue(store.users.isEmpty())
        assertTrue(store.tokens.isEmpty())
    }

    @Test
    fun testAccessTokenAuthenticatesItsUser() = runTest {
        // Given
        val session = signIn()

        // When / Then
        assertEquals(session.user.id, service.authenticate(session.tokens.accessToken))
    }

    @Test
    fun testRefreshTokenCannotBeUsedAsAccessToken() = runTest {
        // Given
        val tokens = signIn().tokens

        // When / Then: the long-lived token only works at the refresh endpoint
        assertNull(service.authenticate(tokens.refreshToken))
    }

    @Test
    fun testAccessTokenExpiresAfterFifteenMinutes() = runTest {
        // Given
        val tokens = signIn().tokens

        // When / Then: valid just before…
        now = now.plusSeconds(15 * 60 - 1)
        assertNotNull(service.authenticate(tokens.accessToken))

        // …and not at the expiry instant
        now = now.plusSeconds(1)
        assertNull(service.authenticate(tokens.accessToken))
    }

    @Test
    fun testUnknownOrOversizedTokenIsRejected() = runTest {
        // Given
        signIn()

        // When / Then
        assertNull(service.authenticate("not-a-real-token"))
        assertNull(service.authenticate("a".repeat(129)), "Oversized tokens are refused before hashing or a database lookup")
    }

    @Test
    fun testRefreshIssuesNewPairInTheSameFamily() = runTest {
        // Given
        val session = signIn()
        val familyId = store.tokenFor(sha256(session.tokens.refreshToken))?.familyId

        // When
        val refreshed = assertNotNull(service.refresh(session.tokens.refreshToken))

        // Then: new tokens, same session family, and the new access token works
        assertNotEquals(session.tokens.accessToken, refreshed.accessToken)
        assertNotEquals(session.tokens.refreshToken, refreshed.refreshToken)
        assertEquals(familyId, store.tokenFor(sha256(refreshed.refreshToken))?.familyId)
        assertEquals(session.user.id, service.authenticate(refreshed.accessToken))
    }

    @Test
    fun testRefreshTokenIsSingleUse() = runTest {
        // Given
        val tokens = signIn().tokens

        // When
        service.refresh(tokens.refreshToken)

        // Then: rotated — the old refresh token is spent
        assertEquals(now, store.tokenFor(sha256(tokens.refreshToken))?.usedAt)
    }

    @Test
    fun testReplayedRefreshTokenRevokesTheWholeSession() = runTest {
        // Given: the legitimate app refreshed, getting a new pair
        val stolen = signIn().tokens.refreshToken
        val legitimate = assertNotNull(service.refresh(stolen))

        // When: someone presents the already-used refresh token after the grace period
        now = now.plusSeconds(31)
        val replay = service.refresh(stolen)

        // Then: refused, and every token in the family is killed — including the legitimate new pair
        assertNull(replay)
        assertNull(service.authenticate(legitimate.accessToken))
        assertNull(service.refresh(legitimate.refreshToken))
    }

    @Test
    fun testReplayDoesNotAffectOtherSessions() = runTest {
        // Given: two devices signed in
        val stolen = signIn().tokens.refreshToken
        val otherDevice = signIn()
        service.refresh(stolen)

        // When
        now = now.plusSeconds(31)
        service.refresh(stolen)

        // Then
        assertEquals(otherDevice.user.id, service.authenticate(otherDevice.tokens.accessToken))
    }

    @Test
    fun testRequestsAlreadyInFlightCanStillRefresh() = runTest {
        // Given: one browser tab refreshed the shared cookie
        val session = signIn()
        val first = assertNotNull(service.refresh(session.tokens.refreshToken))

        // When: another tab's request, sent with the same cookie, arrives a moment later
        now = now.plusSeconds(30)
        val second = assertNotNull(service.refresh(session.tokens.refreshToken))

        // Then: both stay signed in, in the same session
        assertEquals(session.user.id, service.authenticate(first.accessToken))
        assertEquals(session.user.id, service.authenticate(second.accessToken))
        assertNotNull(service.refresh(first.refreshToken))
        assertNotNull(service.refresh(second.refreshToken))
    }

    @Test
    fun testReuseIsNotAllowedOnceTheSessionIsRevoked() = runTest {
        // Given
        val session = signIn()
        service.refresh(session.tokens.refreshToken)
        service.signOut(session.tokens.accessToken)

        // When: within the grace period, but after signing out
        now = now.plusSeconds(5)

        // Then
        assertNull(service.refresh(session.tokens.refreshToken))
    }

    @Test
    fun testTheGracePeriodCanBeChanged() = runTest {
        // Given
        val strict = TokenService(store, google, config.copy(refreshReuseGraceSeconds = 0), now = { now })
        val tokens = assertIs<SignInResult.Success>(strict.signInWithGoogle(GUY_ID_TOKEN)).tokens
        strict.refresh(tokens.refreshToken)

        // When
        now = now.plusSeconds(1)

        // Then
        assertNull(strict.refresh(tokens.refreshToken))
    }

    @Test
    fun testAccessTokenCannotBeUsedToRefresh() = runTest {
        // Given
        val tokens = signIn().tokens

        // When / Then
        assertNull(service.refresh(tokens.accessToken))
    }

    @Test
    fun testExpiredRefreshTokenIsRejected() = runTest {
        // Given: sixty days and a moment later
        val tokens = signIn().tokens
        now = now.plus(Duration.ofDays(60)).plusSeconds(1)

        // When / Then
        assertNull(service.refresh(tokens.refreshToken))
    }

    @Test
    fun testUnknownRefreshTokenIsRejected() = runTest {
        // When / Then
        assertNull(service.refresh("not-a-real-token"))
        assertTrue(store.revokedFamilies.isEmpty())
    }

    @Test
    fun testSignOutRevokesBothTokens() = runTest {
        // Given
        val tokens = signIn().tokens

        // When
        service.signOut(tokens.accessToken)

        // Then
        assertNull(service.authenticate(tokens.accessToken))
        assertNull(service.refresh(tokens.refreshToken))
    }

    @Test
    fun testSignOutWithRefreshTokenAlsoWorks() = runTest {
        // Given: the web app only holds the refresh cookie at sign-out time
        val tokens = signIn().tokens

        // When
        service.signOut(tokens.refreshToken)

        // Then
        assertNull(service.authenticate(tokens.accessToken))
    }

    @Test
    fun testSignOutLeavesOtherDevicesSignedIn() = runTest {
        // Given
        val phone = signIn()
        val desktop = signIn()

        // When
        service.signOut(phone.tokens.accessToken)

        // Then
        assertEquals(desktop.user.id, service.authenticate(desktop.tokens.accessToken))
    }

    @Test
    fun testSignOutWithUnknownTokenDoesNothing() = runTest {
        // Given
        val session = signIn()

        // When
        service.signOut("not-a-real-token")

        // Then
        assertTrue(store.revokedFamilies.isEmpty())
        assertEquals(session.user.id, service.authenticate(session.tokens.accessToken))
    }

    @Test
    fun testUserLooksUpTheSignedInAccount() = runTest {
        // Given
        val signedIn = signIn()

        // When
        val user = service.user(signedIn.user.id)
        val unknown = service.user(UUID.randomUUID())

        // Then
        assertEquals(signedIn.user, user)
        assertEquals(null, unknown)
    }

    private companion object {
        const val GUY_ID_TOKEN = "google-id-token-guy"
        const val STRANGER_ID_TOKEN = "google-id-token-stranger"
    }
}
