package com.guturner.longbox.server.sorting.persistence

import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.givenUser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** V11 renumbers every container's slot for 6-container shelves (FEAT-34). Run alone, as the database stood before V11. */
class SixSlotShelvesMigrationTest {

    private lateinit var db: Database
    private lateinit var store: JdbcContainerStore
    private lateinit var owner: UUID
    private lateinit var stranger: UUID

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
        store = JdbcContainerStore(db)
        runBlocking {
            owner = db.givenUser("guy@example.com")
            stranger = db.givenUser("stranger@example.com")
        }
    }

    /** Containers in slots saved when shelves held 3, as they were before V11. */
    private suspend fun givenLegacySlots(
        userId: UUID,
        vararg slots: Int,
    ) = slots.forEachIndexed { index, slot ->
        val container = store.insert(userId, UUID.randomUUID(), "Box ${index + 1}", ContainerKind.LONG_BOX)
        db.transaction {
            prepareStatement("update container set sort_order = ? where id = ?").use {
                it.setInt(1, slot)
                it.setObject(2, UUID.fromString(container.id.value))
                it.executeUpdate()
            }
        }
    }

    private suspend fun migrate() {
        val sql = checkNotNull(javaClass.getResource("/db/migration/V11__six_slot_shelves.sql")).readText()
        db.transaction { createStatement().use { it.execute(sql) } }
    }

    private suspend fun slots(userId: UUID): List<Pair<String, Int>> = store.list(userId).map { it.name to it.sortOrder }

    @Test
    fun testEveryContainerStaysOnItsShelfInItsPlace() = runTest {
        // Given: three on shelf 1, two on shelf 2, and one alone in the middle of shelf 4
        givenLegacySlots(owner, 1, 2, 3, 4, 5, 11)

        // When
        migrate()

        // Then
        assertEquals(listOf("Box 1" to 1, "Box 2" to 2, "Box 3" to 3, "Box 4" to 7, "Box 5" to 8, "Box 6" to 20), slots(owner))
    }

    @Test
    fun testMatchesTheClientsWidening() = runTest {
        // Given
        val legacy = (1..12).toList().toIntArray()
        givenLegacySlots(owner, *legacy)

        // When
        migrate()

        // Then: a cached layout widened on a device agrees with the server's
        assertEquals(legacy.map { ShelfLayout.widenedSlot(it, from = 3, to = 6) }, slots(owner).map { it.second })
    }

    @Test
    fun testEachAccountsShelvesAreRenumberedSeparately() = runTest {
        // Given
        givenLegacySlots(owner, 4)
        givenLegacySlots(stranger, 1, 4)

        // When
        migrate()

        // Then
        assertEquals(listOf("Box 1" to 7), slots(owner))
        assertEquals(listOf("Box 1" to 1, "Box 2" to 7), slots(stranger))
    }
}
