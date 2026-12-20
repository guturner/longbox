package com.guturner.longbox.server.session.ports

import com.guturner.longbox.server.session.entities.AppUser
import java.time.Instant
import java.util.UUID

enum class TokenKind { ACCESS, REFRESH }

data class StoredToken(
    val userId: UUID,
    val kind: TokenKind,
    val familyId: UUID,
    val expiresAt: Instant,
    val usedAt: Instant?,
    val revokedAt: Instant?,
)

interface AuthStore {
    suspend fun upsertUser(
        googleSub: String,
        email: String,
        displayName: String?,
    ): AppUser
    suspend fun user(id: UUID): AppUser?
    suspend fun insertToken(
        hash: ByteArray,
        userId: UUID,
        kind: TokenKind,
        familyId: UUID,
        expiresAt: Instant,
    ): Int
    suspend fun findToken(hash: ByteArray): StoredToken?

    /** Atomically marks a refresh token used. Returns false if it was already used (replay). */
    suspend fun markUsed(
        hash: ByteArray,
        now: Instant,
    ): Boolean
    suspend fun revokeFamily(
        familyId: UUID,
        now: Instant,
    ): Int
    suspend fun deleteExpired(now: Instant): Int
}
