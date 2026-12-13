package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.Fixtures.batmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.comicBook
import com.guturner.longbox.domain.Fixtures.comicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-47: dividers stand at their own places among a box's comics. */
class BoxContentsTest {

    private val comics = (1..4).map { comicBookCollectionEntry(comicBook(it.toLong(), batmanComicBookSeries, "$it"), addedAtMillis = it.toLong()) }

    private fun divider(
        id: String,
        position: Int,
    ) = ComicBookDivider(ComicBookDividerId(id), id.uppercase(), ComicBookDividerColor.BLUE, position)

    /** The box as "e1", "A", "e2"…: entry ids for comics, titles for dividers. */
    private fun List<BoxItem>.shown() = map {
        when (it) {
            is BoxItem.Comic -> it.entry.id.value
            is BoxItem.Divider -> it.divider.title
        }
    }

    private fun List<ComicBookDivider>.positions() = associate { it.id.value to it.position }

    @Test
    fun testDividersStandAtTheirPositionsAmongTheComics() {
        // When: positions count everything in the box, dividers included
        val box = BoxContents.of(comics, listOf(divider("b", 3), divider("a", 0)))

        // Then
        assertEquals(listOf("A", "e1", "e2", "B", "e3", "e4"), box.shown())
    }

    @Test
    fun testADividerPastTheEndStandsLast() {
        // When
        val box = BoxContents.of(comics.take(1), listOf(divider("a", 40)))

        // Then
        assertEquals(listOf("e1", "A"), box.shown())
    }

    @Test
    fun testABoxOfOnlyDividers() {
        // Then
        assertEquals(listOf("A", "B"), BoxContents.of(emptyList(), listOf(divider("a", 0), divider("b", 1))).shown())
        assertEquals(emptyList(), BoxContents.of(emptyList(), emptyList()).shown())
    }

    @Test
    fun testFittingLeavesDividersInTheirPlacesAlone() {
        // Given
        val dividers = listOf(divider("a", 0), divider("b", 3))

        // When / Then
        assertEquals(mapOf("a" to 0, "b" to 3), BoxContents.fit(dividers, comicCount = 4).positions())
        assertEquals(emptyList(), BoxContents.fit(emptyList(), comicCount = 4))
    }

    @Test
    fun testADividerPutWhereAnotherStandsTakesItsPlace() {
        // Given: B is dropped where A stands; C is right behind A
        val dividers = listOf(divider("a", 2), divider("b", 2), divider("c", 3))

        // When
        val fitted = BoxContents.fit(dividers, comicCount = 4, placed = ComicBookDividerId("b"))

        // Then: A makes way, and so does C, which A would land on
        assertEquals(mapOf("b" to 2, "a" to 3, "c" to 4), fitted.positions())
    }

    @Test
    fun testDividersPastTheEndMoveToTheEndInOrder() {
        // Given: a 2-comic box with dividers at 1, 40 and 45 (its places run 0..4)
        val dividers = listOf(divider("a", 1), divider("b", 40), divider("c", 45))

        // When
        val fitted = BoxContents.fit(dividers, comicCount = 2)

        // Then
        assertEquals(mapOf("a" to 1, "b" to 3, "c" to 4), fitted.positions())
    }

    @Test
    fun testMovingToTheEndPushesEarlierOnesBackOnlyAsFarAsNeeded() {
        // Given: an empty box with three dividers, all asked to be at 9
        val dividers = listOf(divider("a", 9), divider("b", 9), divider("c", 9))

        // When
        val fitted = BoxContents.fit(dividers, comicCount = 0, placed = ComicBookDividerId("c"))

        // Then: the one just placed comes first, and they fill the box's three places
        assertEquals(mapOf("c" to 0, "a" to 1, "b" to 2), fitted.positions())
    }

    @Test
    fun testANegativePositionCountsAsTheFront() {
        // Then
        assertEquals(mapOf("a" to 0), BoxContents.fit(listOf(divider("a", -3)), comicCount = 4).positions())
    }
}
