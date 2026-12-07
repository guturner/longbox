package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.Fixtures.absolutePowerStoryArc
import com.guturner.longbox.domain.Fixtures.batmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.comicBook
import com.guturner.longbox.domain.Fixtures.comicBookCollectionEntry
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FEAT-33: the story arc filter covers Metron's arcs and the user's own. */
class StoryArcKeyTest {

    private val readingOrder = UserStoryArcRef(UserStoryArcId("mine"), "Batman reading order")

    /** Absolute Power saved to the user's list. */
    private val savedAbsolutePower = UserStoryArcRef(UserStoryArcId("saved"), "Absolute Power", catalogId = absolutePowerStoryArc.id)

    private val inAbsolutePower = comicBookCollectionEntry(comicBook(1, batmanComicBookSeries, "1", arcs = listOf(absolutePowerStoryArc)), addedAtMillis = 1)
    private val plain = comicBookCollectionEntry(comicBook(2, batmanComicBookSeries, "2"), addedAtMillis = 2)

    private fun ComicBookCollectionEntry.with(vararg arcs: UserStoryArcRef) = copy(userStoryArcs = arcs.toList())

    @Test
    fun testASavedMetronArcFiltersAsMetrons() {
        // Then
        assertEquals(StoryArcKey.Catalog(absolutePowerStoryArc.id), StoryArcKey.of(savedAbsolutePower))
        assertEquals(StoryArcKey.Custom(readingOrder.id), StoryArcKey.of(readingOrder))
        assertEquals(StoryArcKey.Custom(readingOrder.id), StoryArcKey.of(UserStoryArc(readingOrder.id, readingOrder.name)))
    }

    @Test
    fun testFilterByAnArcOfYourOwn() {
        // Given
        val filter = ComicBookCollectionQueryFilter(storyArcs = setOf(StoryArcKey.Custom(readingOrder.id)))

        // Then
        assertTrue(filter.matches(plain.with(readingOrder)))
        assertFalse(filter.matches(plain))
        assertFalse(filter.matches(inAbsolutePower))
    }

    @Test
    fun testAMetronArcIncludesComicsAttachedByHand() {
        // Given: Metron doesn't list issue 2 in Absolute Power, but the user attached it
        val filter = ComicBookCollectionQueryFilter(storyArcs = setOf(StoryArcKey.Catalog(absolutePowerStoryArc.id)))

        // Then
        assertTrue(filter.matches(inAbsolutePower))
        assertTrue(filter.matches(plain.with(savedAbsolutePower)))
        assertFalse(filter.matches(plain))
    }

    @Test
    fun testArcsFilterTogetherWithOr() {
        // Given
        val filter = ComicBookCollectionQueryFilter(storyArcs = setOf(StoryArcKey.Catalog(absolutePowerStoryArc.id), StoryArcKey.Custom(readingOrder.id)))

        // Then
        assertTrue(filter.matches(inAbsolutePower))
        assertTrue(filter.matches(plain.with(readingOrder)))
        assertFalse(filter.matches(plain))
    }

    @Test
    fun testTextSearchFindsArcsOfYourOwn() {
        // Then
        assertTrue(ComicBookCollectionQueryFilter(text = "reading order").matches(plain.with(readingOrder)))
        assertFalse(ComicBookCollectionQueryFilter(text = "reading order").matches(plain))
    }

    @Test
    fun testTheArcMenuListsMetronArcsAndYourOwnOnce() {
        // Given: one comic in Absolute Power by Metron and by hand, one attached by hand only
        val pending = ComicBookCollectionEntry(
            ComicBookCollectionEntryId("p"),
            "000000000000",
            ComicBookCollectionEntryLifecycleState.PENDING,
            null,
            null,
            0,
            userStoryArcs = listOf(readingOrder),
        )
        val entries = listOf(inAbsolutePower.with(savedAbsolutePower, readingOrder), plain.with(savedAbsolutePower), pending)

        // When
        val facets = ComicBookCollectionFacets.from(entries).storyArcs

        // Then: Absolute Power once, counting both comics; the user's own arc, even on a comic still being looked up
        assertEquals(
            listOf(
                Facet<StoryArcKey>(StoryArcKey.Catalog(absolutePowerStoryArc.id), "Absolute Power", 2),
                Facet<StoryArcKey>(StoryArcKey.Custom(readingOrder.id), "Batman reading order", 2),
            ),
            facets,
        )
    }
}
