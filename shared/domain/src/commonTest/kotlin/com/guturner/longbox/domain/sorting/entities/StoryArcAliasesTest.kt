package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.Fixtures.absolutePowerStoryArc
import com.guturner.longbox.domain.Fixtures.batmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.comicBook
import com.guturner.longbox.domain.Fixtures.comicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** FEAT-46: the user's names for arcs, by the arc they stand for. */
class StoryArcAliasesTest {

    private val knightfall = StoryArcRef(StoryArcId(42), "Knightfall")
    private val savedAbsolutePower = UserStoryArc(UserStoryArcId("ap"), "Absolute Power", catalogId = absolutePowerStoryArc.id, alias = "AP Event")
    private val savedKnightfall = UserStoryArc(UserStoryArcId("kf"), "Knightfall", catalogId = knightfall.id)
    private val readingOrder = UserStoryArc(UserStoryArcId("ro"), "Reading order", alias = "Start here")

    private val aliases = StoryArcAliases.of(listOf(savedAbsolutePower, savedKnightfall, readingOrder))

    @Test
    fun testOnlyArcsWithAnAliasAreKept() {
        // Then
        assertEquals("AP Event", aliases[StoryArcKey.Catalog(absolutePowerStoryArc.id)])
        assertEquals("Start here", aliases[StoryArcKey.Custom(UserStoryArcId("ro"))])
        assertNull(aliases[StoryArcKey.Catalog(knightfall.id)])
        assertEquals(StoryArcAliases.NONE, StoryArcAliases.of(listOf(savedKnightfall)))
    }

    @Test
    fun testAComicSortsByItsFirstArcWithAnAlias() {
        // Given: Knightfall comes first, but only Absolute Power has an alias
        val entry = comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1", arcs = listOf(knightfall, absolutePowerStoryArc)), addedAtMillis = 1)

        // When / Then
        assertEquals("AP Event", aliases.sortNameOf(entry))
        assertEquals(listOf("AP Event"), aliases.aliasesOf(entry))
    }

    @Test
    fun testWithoutAnAliasAComicSortsByItsFirstArcsOwnName() {
        // Given
        val entry = comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1", arcs = listOf(knightfall)), addedAtMillis = 1)

        // When / Then
        assertEquals("Knightfall", aliases.sortNameOf(entry))
        assertEquals("Knightfall", StoryArcAliases.NONE.sortNameOf(entry))
        assertEquals(emptyList(), aliases.aliasesOf(entry))
    }

    @Test
    fun testArcsAttachedByHandCountToo() {
        // Given: a comic in no catalog arc, attached by hand to the user's own
        val entry = comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1"), addedAtMillis = 1)
            .copy(userStoryArcs = listOf(UserStoryArcRef(UserStoryArcId("ro"), "Reading order")))

        // When / Then
        assertEquals("Start here", aliases.sortNameOf(entry))
        assertEquals("Reading order", StoryArcAliases.NONE.sortNameOf(entry))
    }

    @Test
    fun testAComicInNoArcHasNoSortName() {
        // Then
        assertNull(aliases.sortNameOf(comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1"), addedAtMillis = 1)))
        assertNull(aliases.sortNameOf(comicBookCollectionEntry(null, addedAtMillis = 2)))
    }

    @Test
    fun testAliasesAreTheSameWhenTheyNameTheSameArcsAlike() {
        // Given: read again from the server, so not the same object
        fun aliases(alias: String?) = StoryArcAliases.of(listOf(UserStoryArc(UserStoryArcId("a"), "Knightfall", catalogId = StoryArcId(42), alias = alias)))

        // Then: a screen sorted by them isn't redrawn for nothing
        assertEquals(aliases("Bane"), aliases("Bane"))
        assertEquals(aliases("Bane").hashCode(), aliases("Bane").hashCode())
        assertNotEquals(aliases("Bane"), aliases(null))
        assertFalse(aliases("Bane").equals("Bane"))
    }
}
