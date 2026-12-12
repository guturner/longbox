package com.guturner.longbox.server.marketplace.persistence

import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.givenUser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** [JdbcPreferredSellerStore] against a real, migrated Postgres. Skipped when Docker isn't running. */
class JdbcPreferredSellerStoreTest {

    private lateinit var db: Database
    private lateinit var store: JdbcPreferredSellerStore
    private lateinit var owner: UUID
    private lateinit var stranger: UUID

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
        store = JdbcPreferredSellerStore(db)
        runBlocking {
            owner = db.givenUser("guy@example.com")
            stranger = db.givenUser("stranger@example.com")
        }
    }

    @Test
    fun testANewAccountHasNoPreferredSellers() = runTest {
        assertTrue(store.list(owner).isEmpty())
    }

    @Test
    fun testReplaceKeepsTheOrderGiven() = runTest {
        // Given / When
        store.replace(owner, listOf("tfaw", "mycomicshop"))

        // Then
        assertEquals(listOf("tfaw", "mycomicshop"), store.list(owner))
    }

    @Test
    fun testReplaceSwapsTheWholeList() = runTest {
        // Given
        store.replace(owner, listOf("tfaw", "mycomicshop"))

        // When
        val now = store.replace(owner, listOf("midtowncomics"))

        // Then
        assertEquals(listOf("midtowncomics"), now)
        assertEquals(listOf("midtowncomics"), store.list(owner))
    }

    @Test
    fun testEachAccountHasItsOwnList() = runTest {
        // Given / When
        store.replace(owner, listOf("tfaw"))
        store.replace(stranger, listOf("midtowncomics"))

        // Then
        assertEquals(listOf("tfaw"), store.list(owner))
        assertEquals(listOf("midtowncomics"), store.list(stranger))
    }

    @Test
    fun testTheSameSellerInAnotherCaseIsRefusedAndNothingChanges() = runTest {
        // Given
        store.replace(owner, listOf("tfaw"))

        // When / Then: the database backs up the route's own check
        assertFailsWith<Exception> { store.replace(owner, listOf("mycomicshop", "MyComicShop")) }
        assertEquals(listOf("tfaw"), store.list(owner))
    }
}
