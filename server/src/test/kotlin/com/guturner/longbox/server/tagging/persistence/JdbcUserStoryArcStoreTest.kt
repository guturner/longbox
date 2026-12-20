package com.guturner.longbox.server.tagging.persistence

import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.collecting.persistence.JdbcCollectionStore
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.givenUser
import com.guturner.longbox.server.tagging.ports.SaveArcResult
import com.guturner.longbox.server.tagging.ports.SavedCatalogArc
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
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

    @Test
    fun testACatalogArcKeepsItsSource() = runTest {
        // Given
        val dcKo = UserStoryArcDraft("DC K.O.", catalogId = StoryArcId(61292, IntegrationId.COMICVINE))

        // When
        saved(dcKo)

        // Then
        assertEquals(StoryArcId(61292, IntegrationId.COMICVINE), store.list(owner).single().catalogId)
    }

    @Test
    fun testTheSameNumberInTwoCatalogsIsTwoArcs() = runTest {
        // Given
        saved(knightfall)

        // When: ComicVine's arc 42 is another arc entirely
        val other = store.insert(owner, UUID.randomUUID(), UserStoryArcDraft("Court of Owls", catalogId = StoryArcId(42, IntegrationId.COMICVINE)))

        // Then
        assertIs<SaveArcResult.Saved>(other)
        assertEquals(2, store.list(owner).size)
    }

    @Test
    fun testChangingAnArcToOneAlreadySavedFromTheSameCatalogClashes() = runTest {
        // Given
        saved(UserStoryArcDraft("DC K.O.", catalogId = StoryArcId(61292, IntegrationId.COMICVINE)))
        val arc = saved(knightfall)

        // When
        val changed = store.update(owner, arc.uuid, knightfall.copy(catalogId = StoryArcId(61292, IntegrationId.COMICVINE)))
        val elsewhere = store.update(owner, arc.uuid, knightfall.copy(catalogId = StoryArcId(61292)))

        // Then
        assertEquals(SaveArcResult.Clash, changed)
        assertIs<SaveArcResult.Saved>(elsewhere)
        assertEquals(StoryArcId(61292), store.list(owner).first { it.id == arc.id }.catalogId)
    }

    @Test
    fun testCatalogArcsOutsideACatalog() = runTest {
        // Given
        val metronArc = saved(knightfall)
        val theirs = saved(knightfall, userId = stranger)
        saved(UserStoryArcDraft("DC K.O.", catalogId = StoryArcId(61292, IntegrationId.COMICVINE)))
        saved(readingOrder)

        // When
        val outside = store.catalogArcsOutside(IntegrationId.COMICVINE)

        // Then: everyone's Metron arcs, not ComicVine's or arcs of their own
        assertEquals(
            setOf(SavedCatalogArc(metronArc.uuid, "Knightfall", StoryArcId(42)), SavedCatalogArc(theirs.uuid, "Knightfall", StoryArcId(42))),
            outside.toSet(),
        )
    }

    @Test
    fun testRelinkMovesAnArcToAnotherCatalog() = runTest {
        // Given
        val arc = saved(knightfall)

        // When
        val moved = store.relink(arc.uuid, StoryArcId(9, IntegrationId.COMICVINE))

        // Then: everything else stays as the user left it
        assertTrue(moved)
        val relinked = store.list(owner).single()
        assertEquals(StoryArcId(9, IntegrationId.COMICVINE), relinked.catalogId)
        assertEquals("Knightfall", relinked.name)
        assertEquals(UserStoryArcColor.RED, relinked.color)
    }

    @Test
    fun testRelinkLeavesADuplicateAlone() = runTest {
        // Given: the same arc saved from both catalogs
        val metronArc = saved(knightfall)
        saved(UserStoryArcDraft("Knightfall (ComicVine)", catalogId = StoryArcId(9, IntegrationId.COMICVINE)))

        // When
        val moved = store.relink(metronArc.uuid, StoryArcId(9, IntegrationId.COMICVINE))

        // Then
        assertFalse(moved)
        assertEquals(StoryArcId(42), store.list(owner).first { it.id == metronArc.id }.catalogId)
        assertFalse(store.relink(UUID.randomUUID(), StoryArcId(9, IntegrationId.COMICVINE)))
    }

    @Test
    fun testAttachedArcsCarryTheirSource() = runTest {
        // Given
        val arc = saved(UserStoryArcDraft("DC K.O.", catalogId = StoryArcId(61292, IntegrationId.COMICVINE)))
        val entryId = givenEntry("761941385480")
        store.attach(owner, arc.uuid, listOf(entryId))

        // When
        val attached = entries.list(owner).single().userStoryArcs.single()

        // Then
        assertEquals(StoryArcId(61292, IntegrationId.COMICVINE), attached.catalogId)
    }

    @Test
    fun testAnAliasIsSavedChangedAndListed() = runTest {
        // Given (FEAT-46)
        val arc = saved(knightfall.copy(alias = "Bane Saga"))

        // When
        store.update(owner, arc.uuid, knightfall.copy(alias = "The Fall"))

        // Then: the arc keeps the catalog's name
        val listed = store.list(owner).single()
        assertEquals("Knightfall", listed.name)
        assertEquals("The Fall", listed.alias)

        // When: cleared
        store.update(owner, arc.uuid, knightfall)

        // Then
        assertEquals(null, store.list(owner).single().alias)
    }

    @Test
    fun testTheComicsCatalogArcsGoOnTheListOnce() = runTest {
        // Given: Knightfall is already saved, with a colour (FEAT-46)
        saved(knightfall)
        val zeroYear = StoryArcRef(StoryArcId(7), "Zero Year")
        val dcKo = StoryArcRef(StoryArcId(42, IntegrationId.COMICVINE), "DC K.O.")

        // When
        val added = store.addCatalogArcs(owner, listOf(StoryArcRef(StoryArcId(42), "Knightfall"), zeroYear, zeroYear, dcKo))
        val again = store.addCatalogArcs(owner, listOf(zeroYear))

        // Then: Knightfall left as it was, and nothing on the stranger's list
        assertEquals(2, added)
        assertEquals(0, again)
        val list = store.list(owner)
        assertEquals(listOf("DC K.O.", "Knightfall", "Zero Year"), list.map { it.name })
        assertEquals(UserStoryArcColor.RED, list.single { it.name == "Knightfall" }.color)
        assertEquals(UserStoryArc(list.single { it.name == "Zero Year" }.id, "Zero Year", catalogId = StoryArcId(7)), list.single { it.name == "Zero Year" })
        assertEquals(dcKo.id, list.single { it.name == "DC K.O." }.catalogId)
        assertTrue(store.list(stranger).isEmpty())
        assertEquals(0, store.addCatalogArcs(owner, emptyList()))
    }

    @Test
    fun testACatalogArcTakenOffTheListStaysOffUntilSavedAgain() = runTest {
        // Given
        val arc = saved(knightfall)
        val knightfallRef = StoryArcRef(StoryArcId(42), "Knightfall")

        // When
        store.delete(owner, arc.uuid)

        // Then: the comics don't put it back, for this user only
        assertEquals(0, store.addCatalogArcs(owner, listOf(knightfallRef)))
        assertTrue(store.list(owner).isEmpty())
        assertEquals(1, store.addCatalogArcs(stranger, listOf(knightfallRef)))

        // When: saved again by hand, then taken off the list again
        val again = saved(knightfall)
        store.delete(owner, again.uuid)
        saved(knightfall)
        store.delete(owner, store.list(owner).single().uuid)

        // Then: still off, however many times it went
        assertEquals(0, store.addCatalogArcs(owner, listOf(knightfallRef)))
        assertTrue(store.list(owner).isEmpty())
    }

    @Test
    fun testTakingOffAnArcOfYourOwnRemembersNothing() = runTest {
        // Given
        val mine = saved(readingOrder)

        // When
        assertTrue(store.delete(owner, mine.uuid))

        // Then
        assertFalse(store.delete(owner, mine.uuid))
        assertEquals(1, store.addCatalogArcs(owner, listOf(StoryArcRef(StoryArcId(42), "Knightfall"))))
    }

    @Test
    fun testASortIsSavedPerAccountAndReplaced() = runTest {
        // Given
        val byName = UserStoryArcSort(UserStoryArcSortField.NAME, ascending = false)
        val byAlias = UserStoryArcSort(UserStoryArcSortField.ALIAS, ascending = true)

        // When
        val before = store.sort(owner)
        store.saveSort(owner, byName)
        val afterFirst = store.sort(owner)
        store.saveSort(owner, byAlias)

        // Then: none until chosen; the latest wins; nobody else's changes
        assertNull(before)
        assertEquals(byName, afterFirst)
        assertEquals(byAlias, store.sort(owner))
        assertNull(store.sort(stranger))
    }

    @Test
    fun testTheMigrationAllowsEverySortField() = runTest {
        // Then
        UserStoryArcSortField.entries.forEach { field ->
            store.saveSort(owner, UserStoryArcSort(field))
            assertEquals(UserStoryArcSort(field), store.sort(owner))
        }
    }
}
