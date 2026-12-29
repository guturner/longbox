package com.guturner.longbox.server.session.services

import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.session.entities.AppUser
import com.guturner.longbox.server.session.entities.GoogleIdentityVerifier
import com.guturner.longbox.server.session.ports.AuthStore
import com.guturner.longbox.server.session.ports.TokenKind
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.UUID

data class IssuedTokens(
    val accessToken: String,
    val accessExpiresInSeconds: Long,
    val refreshToken: String,
    val refreshExpiresInSeconds: Long,
)

sealed interface SignInResult {
    data class Success(
        val user: AppUser,
        val tokens: IssuedTokens,
    ) : SignInResult
    data object InvalidToken : SignInResult
    data object NotAllowed : SignInResult
}

/** Who an ID token says someone is, if they may use this server. */
sealed interface Identification {
    data class Known(val user: AppUser) : Identification
    data object InvalidToken : Identification
    data object NotAllowed : Identification
}

/**
 * Opaque, random bearer tokens (256 bits from SecureRandom; OWASP asks for >= 64 bits of entropy)
 * stored as SHA-256 hashes. Short-lived access tokens plus rotating, single-use refresh tokens with
 * replay detection, as RFC 9700 §4.14 recommends for public clients.
 */
class TokenService(
    private val store: AuthStore,
    private val google: GoogleIdentityVerifier,
    private val config: AuthConfig,
    private val now: () -> Instant = Instant::now,
) {
    private val random = SecureRandom()

    /** Apps from before FIX-103 sign in with Google themselves, and send the ID token they got. */
    suspend fun signInWithGoogle(idToken: String): SignInResult = when (val identity = identify(idToken)) {
        Identification.InvalidToken -> SignInResult.InvalidToken
        Identification.NotAllowed -> SignInResult.NotAllowed
        is Identification.Known -> SignInResult.Success(identity.user, startSession(identity.user))
    }

    suspend fun identify(idToken: String): Identification {
        val identity = google.verify(idToken) ?: return Identification.InvalidToken
        if (identity.email !in config.allowedEmails) return Identification.NotAllowed
        return Identification.Known(store.upsertUser(identity.subject, identity.email, identity.name))
    }

    /** New token family per sign-in, i.e. a fresh session id after authentication (no fixation). */
    suspend fun startSession(user: AppUser): IssuedTokens = issue(user.id, UUID.randomUUID())

    /**
     * Returns null for unknown, expired, revoked or replayed refresh tokens. A token presented again
     * within [AuthConfig.refreshReuseGraceSeconds] of its first use is the same client sending several
     * requests at once (a browser's tabs share one cookie), so it's refreshed too.
     */
    suspend fun refresh(refreshToken: String): IssuedTokens? {
        val hash = hash(refreshToken)
        val stored = store.findToken(hash) ?: return null
        val at = now()
        if (stored.kind != TokenKind.REFRESH || stored.revokedAt != null || stored.expiresAt.isBefore(at)) return null

        if (!store.markUsed(hash, at) && !isConcurrentReuse(hash, at)) {
            // A refresh token was presented again long after its use: assume theft and kill the whole session family.
            store.revokeFamily(stored.familyId, at)
            return null
        }
        return issue(stored.userId, stored.familyId)
    }

    /** Read again: the first use may have landed after this request read the token. */
    private suspend fun isConcurrentReuse(
        hash: ByteArray,
        at: Instant,
    ): Boolean {
        val stored = store.findToken(hash) ?: return false
        val firstUse = stored.usedAt ?: return false
        return stored.revokedAt == null && !firstUse.isBefore(at.minusSeconds(config.refreshReuseGraceSeconds))
    }

    /** The signed-in user's account, or null if it no longer exists. */
    suspend fun user(id: UUID): AppUser? = store.user(id)

    /** Resolves an access token to a user id. */
    suspend fun authenticate(accessToken: String): UUID? {
        if (accessToken.length > MAX_TOKEN_LENGTH) return null
        val stored = store.findToken(hash(accessToken)) ?: return null
        val valid = stored.kind == TokenKind.ACCESS && stored.revokedAt == null && stored.expiresAt.isAfter(now())
        return if (valid) stored.userId else null
    }

    suspend fun signOut(anyToken: String) {
        val stored = store.findToken(hash(anyToken)) ?: return
        store.revokeFamily(stored.familyId, now())
    }

    private suspend fun issue(
        userId: UUID,
        familyId: UUID,
    ): IssuedTokens {
        val access = newToken()
        val refresh = newToken()
        val at = now()
        store.insertToken(hash(access), userId, TokenKind.ACCESS, familyId, at.plusSeconds(config.accessTokenTtlSeconds))
        store.insertToken(hash(refresh), userId, TokenKind.REFRESH, familyId, at.plusSeconds(config.refreshTokenTtlSeconds))
        return IssuedTokens(access, config.accessTokenTtlSeconds, refresh, config.refreshTokenTtlSeconds)
    }

    private fun newToken(): String {
        val bytes = ByteArray(32).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun hash(token: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))

    private companion object {
        const val MAX_TOKEN_LENGTH = 128
    }
}
