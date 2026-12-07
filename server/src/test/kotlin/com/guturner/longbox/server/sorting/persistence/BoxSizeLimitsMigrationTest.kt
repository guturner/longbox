package com.guturner.longbox.server.sorting.persistence

import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.givenUser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** V13 moves comics past a box's new limit (150 short, 300 long) into "Overflow" long boxes (FIX-72). */
class BoxSizeLimitsMigrationTest {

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

    private val Container.uuid: UUID get() = UUID.fromString(id.value)

    private suspend fun givenContainer(
        name: String,
        kind: ContainerKind,
        userId: UUID = owner,
    ) = store.insert(userId, UUID.randomUUID(), name, kind)

    /**
     * Files [count] comics in [box], added one second apart in order, ignoring its limit as the
     * server did before V13. Each comic's barcode is its position in the box, so tests can tell
     * which ones moved.
     */
    private suspend fun givenComicsIn(
        box: Container,
        count: Int,
        userId: UUID = owner,
    ) = db.transaction {
        prepare(
            """
            insert into collection_entry (id, user_id, scanned_code, status, container_id, added_at)
            select gen_random_uuid(), ?, lpad((? * 1000 + n)::text, 12, '0'), 'IN_BOX', ?,
                   timestamptz '2026-01-01 00:00:00+00' + n * interval '1 second'
            from generate_series(1, ?) n
            """.trimIndent(),
            userId,
            box.sortOrder,
            box.uuid,
            count,
        ).update()
    }

    private suspend fun migrate() {
        val sql = checkNotNull(javaClass.getResource("/db/migration/V13__box_size_limits.sql")).readText()
        db.transaction { createStatement().use { it.execute(sql) } }
    }

    private suspend fun counts(userId: UUID = owner): Map<String, Int> = store.list(userId).associate { it.name to it.entryCount }

    /** The positions (1-based, in the order added) of the comics now in [containerName] that came from [from]. */
    private suspend fun positionsIn(
        containerName: String,
        from: Container,
    ): List<Int> = db.transaction {
        prepare(
            """
            select e.scanned_code from collection_entry e join container c on c.id = e.container_id
            where c.user_id = ? and c.name = ? order by e.added_at
            """.trimIndent(),
            owner,
            containerName,
        ).queryList { it.getString(1).toLong() - from.sortOrder * 1000L }
            .filter { it in 1L..999L }
            .map { it.toInt() }
    }

    @Test
    fun testTheNewestComicsPastTheLimitMoveToOverflow() = runTest {
        // Given: a short box holding 153
        val box = givenContainer("Short Box 1", ContainerKind.SHORT_BOX)
        givenComicsIn(box, 153)

        // When
        migrate()

        // Then: the first 150 stay, the last 3 go to a new long box on the next free slot
        assertEquals(mapOf("Short Box 1" to 150, "Overflow" to 3), counts())
        assertEquals(listOf(151, 152, 153), positionsIn("Overflow", from = box))
        val overflow = store.list(owner).single { it.name == "Overflow" }
        assertEquals(ContainerKind.LONG_BOX, overflow.kind)
        assertEquals(2, overflow.sortOrder)
    }

    @Test
    fun testBoxesWithinTheirLimitsAndStacksAreLeftAlone() = runTest {
        // Given: two full boxes and a big stack
        givenComicsIn(givenContainer("Short Box 1", ContainerKind.SHORT_BOX), 150)
        givenComicsIn(givenContainer("Long Box 1", ContainerKind.LONG_BOX), 300)
        givenComicsIn(givenContainer("To Read", ContainerKind.STACK), 400)

        // When
        migrate()

        // Then: no Overflow box
        assertEquals(mapOf("Short Box 1" to 150, "Long Box 1" to 300, "To Read" to 400), counts())
    }

    @Test
    fun testOneOverflowBoxTakesEveryBoxesExtras() = runTest {
        // Given
        givenComicsIn(givenContainer("Short Box 1", ContainerKind.SHORT_BOX), 152)
        givenComicsIn(givenContainer("Long Box 1", ContainerKind.LONG_BOX), 301)

        // When
        migrate()

        // Then
        assertEquals(mapOf("Short Box 1" to 150, "Long Box 1" to 300, "Overflow" to 3), counts())
    }

    @Test
    fun testMoreThanOneBoxOfExtrasStartsAnotherOverflowBox() = runTest {
        // Given: 301 too many
        givenComicsIn(givenContainer("Short Box 1", ContainerKind.SHORT_BOX), 451)

        // When
        migrate()

        // Then
        assertEquals(mapOf("Short Box 1" to 150, "Overflow" to 300, "Overflow 2" to 1), counts())
    }

    @Test
    fun testALongBoxAlreadyNamedOverflowIsSkipped() = runTest {
        // Given: the user already has a long box called Overflow
        givenContainer("Overflow", ContainerKind.LONG_BOX)
        givenComicsIn(givenContainer("Short Box 1", ContainerKind.SHORT_BOX), 151)

        // When
        migrate()

        // Then
        assertEquals(mapOf("Overflow" to 0, "Short Box 1" to 150, "Overflow 2" to 1), counts())
    }

    @Test
    fun testEachAccountGetsItsOwnOverflowBox() = runTest {
        // Given
        givenComicsIn(givenContainer("Mine", ContainerKind.SHORT_BOX), 151)
        givenComicsIn(givenContainer("Theirs", ContainerKind.SHORT_BOX, userId = stranger), 152, userId = stranger)
        givenComicsIn(givenContainer("Neat", ContainerKind.SHORT_BOX, userId = stranger), 10, userId = stranger)

        // When
        migrate()

        // Then
        assertEquals(mapOf("Mine" to 150, "Overflow" to 1), counts(owner))
        assertEquals(mapOf("Theirs" to 150, "Neat" to 10, "Overflow" to 2), counts(stranger))
    }

    @Test
    fun testRunningItAgainChangesNothing() = runTest {
        // Given
        givenComicsIn(givenContainer("Short Box 1", ContainerKind.SHORT_BOX), 155)
        migrate()

        // When
        migrate()

        // Then
        assertEquals(mapOf("Short Box 1" to 150, "Overflow" to 5), counts())
        assertTrue(store.list(owner).none { it.name == "Overflow 2" })
    }
}
