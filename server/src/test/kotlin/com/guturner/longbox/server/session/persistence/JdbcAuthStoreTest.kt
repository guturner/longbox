package com.guturner.longbox.server.session.persistence

import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.rowCount
import com.guturner.longbox.server.session.entities.AppUser
import com.guturner.longbox.server.session.ports.StoredToken
import com.guturner.longbox.server.session.ports.TokenKind
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [JdbcAuthStore] against a real, migrated Postgres. Skipped when Docker isn't running. */
class JdbcAuthStoreTest {

    private lateinit var db: Database
    private lateinit var store: JdbcAuthStore

    private val now = Instant.parse("2026-12-04T12:00:00Z")

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
        store = JdbcAuthStore(db)
    }

    private fun hash(seed: Int) = ByteArray(32) { (it + seed).toByte() }

    private suspend fun givenUser() = store.upsertUser("google-sub-1", "guy@example.com", "Guy")

    @Test
    fun testUpsertUserCreatesAUser() = runTest {
        // When
        val user = givenUser()

        // Then
        assertEquals(AppUser(user.id, "guy@example.com", "Guy"), store.user(user.id))
    }

    @Test
    fun testUpsertUserSameGoogleAccountKeepsTheIdAndUpdatesTheProfile() = runTest {
        // Given
        val first = givenUser()

        // When
        val second = store.upsertUser("google-sub-1", "guy@new.example.com", null)

        // Then
        assertEquals(first.id, second.id)
        assertEquals(AppUser(first.id, "guy@new.example.com", null), store.user(first.id))
        assertEquals(1, db.rowCount("app_user"))
    }

    @Test
    fun testUserUnknownIdReturnsNull() = runTest {
        // When / Then
        assertNull(store.user(UUID.randomUUID()))
    }

    @Test
    fun testInsertTokenCanBeFoundByItsHash() = runTest {
        // Given
        val user = givenUser()
        val familyId = UUID.randomUUID()
        val expiresAt = now.plusSeconds(3_600)

        // When
        val inserted = store.insertToken(hash(1), user.id, TokenKind.REFRESH, familyId, expiresAt)

        // Then
        assertEquals(1, inserted)
        assertEquals(
            StoredToken(user.id, TokenKind.REFRESH, familyId, expiresAt, usedAt = null, revokedAt = null),
            store.findToken(hash(1)),
        )
        assertNull(store.findToken(hash(2)))
    }

    @Test
    fun testMarkUsedSucceedsOnlyOnce() = runTest {
        // Given
        val user = givenUser()
        store.insertToken(hash(1), user.id, TokenKind.REFRESH, UUID.randomUUID(), now.plusSeconds(3_600))

        // When
        val first = store.markUsed(hash(1), now)
        val replay = store.markUsed(hash(1), now.plusSeconds(5))

        // Then
        assertTrue(first)
        assertFalse(replay, "a second use is a replay")
        assertEquals(now, store.findToken(hash(1))?.usedAt)
    }

    @Test
    fun testMarkUsedUnknownTokenReturnsFalse() = runTest {
        // When / Then
        assertFalse(store.markUsed(hash(9), now))
    }

    @Test
    fun testRevokeFamilyRevokesOnlyThatFamily() = runTest {
        // Given
        val user = givenUser()
        val stolen = UUID.randomUUID()
        val other = UUID.randomUUID()
        store.insertToken(hash(1), user.id, TokenKind.ACCESS, stolen, now.plusSeconds(900))
        store.insertToken(hash(2), user.id, TokenKind.REFRESH, stolen, now.plusSeconds(3_600))
        store.insertToken(hash(3), user.id, TokenKind.REFRESH, other, now.plusSeconds(3_600))

        // When
        val revoked = store.revokeFamily(stolen, now)
        val revokedAgain = store.revokeFamily(stolen, now.plusSeconds(5))

        // Then
        assertEquals(2, revoked)
        assertEquals(0, revokedAgain, "already-revoked tokens keep their first revocation time")
        assertEquals(now, store.findToken(hash(1))?.revokedAt)
        assertEquals(now, store.findToken(hash(2))?.revokedAt)
        assertNull(assertNotNull(store.findToken(hash(3))).revokedAt)
    }

    @Test
    fun testATokenIssuedIntoARevokedFamilyIsRevokedToo() = runTest {
        // Given: a session revoked by sign-out, while a refresh in flight was still issuing its next tokens
        val user = givenUser()
        val family = UUID.randomUUID()
        store.insertToken(hash(1), user.id, TokenKind.REFRESH, family, now.plusSeconds(3_600))
        store.revokeFamily(family, now)

        // When: the refresh's new tokens land after the revocation
        store.insertToken(hash(2), user.id, TokenKind.ACCESS, family, now.plusSeconds(900))
        store.insertToken(hash(3), user.id, TokenKind.REFRESH, family, now.plusSeconds(3_600))

        // Then: they're as revoked as the family, so sign-out can't be outrun
        assertEquals(now, store.findToken(hash(2))?.revokedAt)
        assertEquals(now, store.findToken(hash(3))?.revokedAt)
    }

    @Test
    fun testDeleteExpiredRemovesOnlyExpiredTokens() = runTest {
        // Given
        val user = givenUser()
        store.insertToken(hash(1), user.id, TokenKind.ACCESS, UUID.randomUUID(), now.minusSeconds(1))
        store.insertToken(hash(2), user.id, TokenKind.REFRESH, UUID.randomUUID(), now.plusSeconds(1))

        // When
        val deleted = store.deleteExpired(now)

        // Then
        assertEquals(1, deleted)
        assertNull(store.findToken(hash(1)))
        assertNotNull(store.findToken(hash(2)))
    }
}
