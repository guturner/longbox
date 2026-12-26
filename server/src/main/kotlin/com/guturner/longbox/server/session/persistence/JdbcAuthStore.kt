package com.guturner.longbox.server.session.persistence

import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.instant
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.session.entities.AppUser
import com.guturner.longbox.server.session.ports.AuthStore
import com.guturner.longbox.server.session.ports.StoredToken
import com.guturner.longbox.server.session.ports.TokenKind
import java.time.Instant
import java.util.UUID

class JdbcAuthStore(private val db: Database) : AuthStore {

    override suspend fun upsertUser(
        googleSub: String,
        email: String,
        displayName: String?,
    ): AppUser = db.transaction {
        prepare(
            """
            insert into app_user (id, google_sub, email, display_name) values (?, ?, ?, ?)
            on conflict (google_sub) do update set email = excluded.email, display_name = excluded.display_name
            returning id, email, display_name
            """.trimIndent(),
            UUID.randomUUID(),
            googleSub,
            email,
            displayName,
        ).querySingle { rs ->
            AppUser(rs.getObject("id", UUID::class.java), rs.getString("email"), rs.getString("display_name"))
        }!!
    }

    override suspend fun user(id: UUID): AppUser? = db.transaction {
        prepare("select id, email, display_name from app_user where id = ?", id).querySingle { rs ->
            AppUser(rs.getObject("id", UUID::class.java), rs.getString("email"), rs.getString("display_name"))
        }
    }

    override suspend fun insertToken(
        hash: ByteArray,
        userId: UUID,
        kind: TokenKind,
        familyId: UUID,
        expiresAt: Instant,
    ) = db.transaction {
        prepare(
            "insert into auth_token (token_hash, user_id, kind, family_id, expires_at) values (?, ?, ?, ?, ?)",
            hash,
            userId,
            kind.name,
            familyId,
            expiresAt,
        ).update()
    }

    /**
     * A token is revoked once anything in its family is: a refresh in flight when the family was revoked (by
     * sign-out, or on a stolen token's reuse) can still save its new tokens after the revocation, and those must not
     * outlive it.
     */
    override suspend fun findToken(hash: ByteArray): StoredToken? = db.transaction {
        prepare(
            """
            select t.user_id, t.kind, t.family_id, t.expires_at, t.used_at,
                   coalesce(t.revoked_at, (select min(f.revoked_at) from auth_token f where f.family_id = t.family_id)) as revoked_at
            from auth_token t where t.token_hash = ?
            """.trimIndent(),
            hash,
        ).querySingle { rs ->
            StoredToken(
                userId = rs.getObject("user_id", UUID::class.java),
                kind = TokenKind.valueOf(rs.getString("kind")),
                familyId = rs.getObject("family_id", UUID::class.java),
                expiresAt = rs.instant("expires_at")!!,
                usedAt = rs.instant("used_at"),
                revokedAt = rs.instant("revoked_at"),
            )
        }
    }

    /** Atomically marks a refresh token used. Returns false if it was already used (replay). */
    override suspend fun markUsed(
        hash: ByteArray,
        now: Instant,
    ): Boolean = db.transaction {
        prepare("update auth_token set used_at = ? where token_hash = ? and used_at is null", now, hash).update() == 1
    }

    override suspend fun revokeFamily(
        familyId: UUID,
        now: Instant,
    ) = db.transaction {
        prepare("update auth_token set revoked_at = ? where family_id = ? and revoked_at is null", now, familyId).update()
    }

    override suspend fun deleteExpired(now: Instant) = db.transaction {
        prepare("delete from auth_token where expires_at < ?", now).update()
    }
}
