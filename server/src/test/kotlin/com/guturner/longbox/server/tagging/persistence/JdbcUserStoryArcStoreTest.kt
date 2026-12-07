package com.guturner.longbox.server.tagging.persistence

import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.collecting.persistence.JdbcCollectionStore
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.givenUser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** [JdbcUserStoryArcStore] against a real, migrated Postgres. Skipped when Docker isn't running. */
class JdbcUserStoryArcStoreTest {

    private lateinit var db: Database
    private lateinit var store: JdbcUserStoryArcStore
    private lateinit var entries: JdbcCollectionStore
    private lateinit var owner: UUID
    private lateinit var stranger: UUID

    private val knightfall = UserStoryArcDraft("Knightfall", "Bane breaks the Bat.", "https://example.com/k.jpg", UserStoryArcColor.RED, StoryArcId(42))
    private val readingOrder = UserStoryArcDraft("Reading order")

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
        store = JdbcUserStoryArcStore(db)
        entries = JdbcCollectionStore(db)
        runBlocking {
            owner = db.givenUser("guy@example.com")
            stranger = db.givenUser("stranger@example.com")
        }
    }

    private suspend fun saved(
        draft: UserStoryArcDraft,
        userId: UUID = owner,
    ): UserStoryArc = assertIs<SaveArcResult.Saved>(store.insert(userId, UUID.randomUUID(), draft)).arc

    private suspend fun givenEntry(
        code: String,
        userId: UUID = owner,
    ): UUID = entries.insertPending(userId, code, Instant.parse("2026-12-01T00:00:00Z"), clientMutationId = null).first

    private val UserStoryArc.uuid: UUID get() = UUID.fromString(id.value)

    @Test
    fun testInsertAndListByName() = runTest {
        // Given
        val arc = saved(knightfall)
        saved(readingOrder)
        saved(UserStoryArcDraft("Theirs"), userId = stranger)

        // When
        val list = store.list(owner)

        // Then
        assertEquals(listOf("Knightfall", "Reading order"), list.map { it.name })
        assertEquals(arc, list.first())
        assertEquals(UserStoryArc(arc.id, "Knightfall", "Bane breaks the Bat.", "https://example.com/k.jpg", UserStoryArcColor.RED, StoryArcId(42)), arc)
    }

    @Test
    fun testAMetronArcGoesOnTheListOnce() = runTest {
        // Given
        saved(knightfall)

        // Then: once per account
        assertEquals(SaveArcResult.Clash, store.insert(owner, UUID.randomUUID(), knightfall.copy(name = "Knightfall Saga")))
        assertIs<SaveArcResult.Saved>(store.insert(stranger, UUID.randomUUID(), knightfall))
    }

    @Test
    fun testArcsOfYourOwnHaveDifferentNames() = runTest {
        // Given
        saved(readingOrder)

        // Then: names differ however they're written, but may match a Metron arc's
        assertEquals(SaveArcResult.Clash, store.insert(owner, UUID.randomUUID(), UserStoryArcDraft("READING ORDER")))
        assertIs<SaveArcResult.Saved>(store.insert(owner, UUID.randomUUID(), UserStoryArcDraft("Knightfall")))
        assertIs<SaveArcResult.Saved>(store.insert(owner, UUID.randomUUID(), knightfall))
    }

    @Test
    fun testUpdate() = runTest {
        // Given
        val arc = saved(readingOrder)

        // When
        val updated = store.update(owner, arc.uuid, UserStoryArcDraft("Bat reading order", "In order.", color = UserStoryArcColor.BLUE))

        // Then
        assertEquals(UserStoryArc(arc.id, "Bat reading order", "In order.", color = UserStoryArcColor.BLUE), assertIs<SaveArcResult.Saved>(updated).arc)
        assertEquals(listOf("Bat reading order"), store.list(owner).map { it.name })
    }

    @Test
    fun testUpdateRefusesClashesAndOtherUsersArcs() = runTest {
        // Given
        val metron = saved(knightfall)
        val mine = saved(readingOrder)
        val other = saved(UserStoryArcDraft("Favourites"))

        // Then
        assertEquals(SaveArcResult.Clash, store.update(owner, other.uuid, UserStoryArcDraft("reading ORDER")))
        assertEquals(SaveArcResult.Clash, store.update(owner, other.uuid, knightfall))
        assertIs<SaveArcResult.Saved>(store.update(owner, mine.uuid, readingOrder.copy(color = UserStoryArcColor.PINK)))
        assertIs<SaveArcResult.Saved>(store.update(owner, metron.uuid, knightfall.copy(color = UserStoryArcColor.GREEN)))
        assertEquals(SaveArcResult.NotFound, store.update(stranger, mine.uuid, readingOrder))
    }

    @Test
    fun testAttachedArcsComeWithTheCollection() = runTest {
        // Given
        val metron = saved(knightfall)
        val mine = saved(readingOrder)
        val first = givenEntry("761941385480")
        val second = givenEntry("761941385481")

        // When
        assertTrue(store.attach(owner, mine.uuid, listOf(first, second)))
        assertTrue(store.attach(owner, metron.uuid, listOf(first, first)))

        // Then: by name, on every comic they're attached to
        val byId = entries.list(owner).associateBy { UUID.fromString(it.id.value) }
        assertEquals(listOf(metron.ref, mine.ref), byId.getValue(first).userStoryArcs)
        assertEquals(listOf(UserStoryArcRef(mine.id, "Reading order")), byId.getValue(second).userStoryArcs)
    }

    @Test
    fun testAttachSkipsOtherPeoplesComicsAndArcs() = runTest {
        // Given
        val mine = saved(readingOrder)
        val theirs = saved(UserStoryArcDraft("Theirs"), userId = stranger)
        val theirComic = givenEntry("761941385480", userId = stranger)
        val myComic = givenEntry("761941385481")

        // When
        val onTheirComic = store.attach(owner, mine.uuid, listOf(theirComic))
        val withTheirArc = store.attach(owner, theirs.uuid, listOf(myComic))

        // Then
        assertTrue(onTheirComic)
        assertFalse(withTheirArc)
        assertTrue(entries.list(stranger).single().userStoryArcs.isEmpty())
        assertTrue(entries.list(owner).single().userStoryArcs.isEmpty())
    }

    @Test
    fun testDetach() = runTest {
        // Given
        val mine = saved(readingOrder)
        val comic = givenEntry("761941385480")
        store.attach(owner, mine.uuid, listOf(comic))

        // When
        val byStranger = store.detach(stranger, mine.uuid, comic)
        val byOwner = store.detach(owner, mine.uuid, comic)
        val again = store.detach(owner, mine.uuid, comic)

        // Then: detaching is idempotent for the owner
        assertFalse(byStranger)
        assertTrue(byOwner)
        assertTrue(again)
        assertTrue(entries.list(owner).single().userStoryArcs.isEmpty())
    }

    @Test
    fun testDeleteTakesTheArcOffItsComics() = runTest {
        // Given
        val mine = saved(readingOrder)
        val comic = givenEntry("761941385480")
        store.attach(owner, mine.uuid, listOf(comic))

        // When
        val byStranger = store.delete(stranger, mine.uuid)
        val byOwner = store.delete(owner, mine.uuid)

        // Then
        assertFalse(byStranger)
        assertTrue(byOwner)
        assertTrue(store.list(owner).isEmpty())
        assertTrue(entries.list(owner).single().userStoryArcs.isEmpty())
    }

    @Test
    fun testRemovingAComicTakesItOffItsArcs() = runTest {
        // Given
        val mine = saved(readingOrder)
        val comic = givenEntry("761941385480")
        store.attach(owner, mine.uuid, listOf(comic))

        // When
        entries.delete(owner, comic)

        // Then: the arc stays on the list
        assertEquals(listOf(mine), store.list(owner))
    }

    @Test
    fun testTheMigrationAllowsEveryColour() = runTest {
        // Then
        UserStoryArcColor.entries.forEach { color -> saved(UserStoryArcDraft("Arc ${color.name}", color = color)) }
        assertEquals(UserStoryArcColor.entries.size, store.list(owner).size)
    }
}
