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

/** V23 renumbers every container's slot for 12-container shelves (FEAT-50). Run alone, as the database stood before V23. */
class TwelveSlotShelvesMigrationTest {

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

    /** Containers in slots saved when shelves held 6, as they were before V23. */
    private suspend fun givenSixSlotShelves(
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
        val sql = checkNotNull(javaClass.getResource("/db/migration/V23__twelve_slot_shelves.sql")).readText()
        db.transaction { createStatement().use { it.execute(sql) } }
    }

    private suspend fun slots(userId: UUID): List<Pair<String, Int>> = store.list(userId).map { it.name to it.sortOrder }

    @Test
    fun testEveryContainerStaysOnItsShelfInItsPlace() = runTest {
        // Given: six on shelf 1 (a full one), two on shelf 2, and one alone in the middle of shelf 4
        givenSixSlotShelves(owner, 1, 2, 3, 4, 5, 6, 7, 8, 22)

        // When
        migrate()

        // Then
        assertEquals(
            listOf("Box 1" to 1, "Box 2" to 2, "Box 3" to 3, "Box 4" to 4, "Box 5" to 5, "Box 6" to 6, "Box 7" to 13, "Box 8" to 14, "Box 9" to 40),
            slots(owner),
        )
    }

    @Test
    fun testMatchesTheClientsWidening() = runTest {
        // Given
        val sixWide = (1..24).toList().toIntArray()
        givenSixSlotShelves(owner, *sixWide)

        // When
        migrate()

        // Then: a cached layout widened on a device agrees with the server's
        assertEquals(sixWide.map { ShelfLayout.widenedSlot(it, from = ShelfLayout.SIX_SLOTS_PER_SHELF) }, slots(owner).map { it.second })
    }

    @Test
    fun testEachAccountsShelvesAreRenumberedSeparately() = runTest {
        // Given
        givenSixSlotShelves(owner, 7)
        givenSixSlotShelves(stranger, 1, 7)

        // When
        migrate()

        // Then
        assertEquals(listOf("Box 1" to 13), slots(owner))
        assertEquals(listOf("Box 1" to 1, "Box 2" to 13), slots(stranger))
    }

    @Test
    fun testUnplacedContainersStayUnplaced() = runTest {
        // Given
        givenSixSlotShelves(owner, 0, 7)

        // When
        migrate()

        // Then
        assertEquals(listOf("Box 1" to 0, "Box 2" to 13), slots(owner))
    }
}
