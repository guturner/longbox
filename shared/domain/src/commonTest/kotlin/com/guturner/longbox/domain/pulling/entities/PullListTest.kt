package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.common.PublisherId
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PullListTest {

    private val dc = Fixtures.dcComicBookPublisher
    private val marvel = Fixtures.marvelComicBookPublisher

    private val batman1 = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "1", publisher = dc)
    private val absoluteBatman1 = Fixtures.comicBook(2, Fixtures.absoluteBatmanComicBookSeries, "1", publisher = dc)
    private val xMen1 = Fixtures.comicBook(3, Fixtures.xMenComicBookSeries, "1", publisher = marvel)

    @Test
    fun testByPublisherMatchesSamePublisher() {
        // Given
        val entry = PullListEntry.ByPublisher("DC Comics")

        // Then
        assertTrue(entry.matches(batman1))
        assertTrue(entry.matches(absoluteBatman1))
        assertFalse(entry.matches(xMen1))
    }

    @Test
    fun testByPublisherIsCaseSensitive() {
        // Given
        val entry = PullListEntry.ByPublisher("dc comics")

        // Then
        assertFalse(entry.matches(batman1)) // "DC Comics" ≠ "dc comics"
    }

    @Test
    fun testBySeriesMatchesSameSeries() {
        // Given
        val entry = PullListEntry.BySeries(
            comicBookSeriesId = Fixtures.batmanComicBookSeries.id,
            seriesName = Fixtures.batmanComicBookSeries.displayName,
            publisherName = dc.name,
        )

        // Then
        assertTrue(entry.matches(batman1))
        assertFalse(entry.matches(absoluteBatman1)) // different series
        assertFalse(entry.matches(xMen1))
    }

    @Test
    fun testBySeriesIgnoresPublisherName() {
        // Given

        // series match is by ID only — publisher name in the entry is just for display
        val entry = PullListEntry.BySeries(
            comicBookSeriesId = Fixtures.batmanComicBookSeries.id,
            seriesName = "whatever",
            publisherName = "wrong publisher",
        )

        // Then
        assertTrue(entry.matches(batman1)) // series ID matches regardless of publisher label
    }

    @Test
    fun testDisplayNameFormatsCorrectly() {
        // Given
        val publisherEntry = PullListEntry.ByPublisher("DC Comics")
        val seriesEntry = PullListEntry.BySeries(ComicBookSeriesId(10), "Batman (2016)", "DC Comics")

        // Then
        assertTrue(publisherEntry.displayName.contains("DC Comics"))
        assertTrue(seriesEntry.displayName.contains("Batman (2016)"))
        assertTrue(seriesEntry.displayName.contains("DC Comics"))
    }
}
