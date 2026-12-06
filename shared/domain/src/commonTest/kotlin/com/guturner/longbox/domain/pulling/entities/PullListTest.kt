package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.common.ComicBookSeriesId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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

    @Test
    fun testByPublisherSkipsExcludedSeries() {
        // Given
        val entry = PullListEntry.ByPublisher(
            publisherName = "DC Comics",
            excludedSeries = listOf(SeriesExclusion(Fixtures.batmanComicBookSeries.id, "Batman (2016)")),
        )

        // Then
        assertFalse(entry.matches(batman1))
        assertTrue(entry.matches(absoluteBatman1))
        assertFalse(entry.matches(xMen1))
    }

    @Test
    fun testBySeriesWithRangeMatchesOnlyIssuesInsideIt() {
        // Given
        val entry = batmanEntry(fromIssue = "5", toIssue = "10")

        // Then
        assertFalse(entry.matches(batman("4")))
        assertTrue(entry.matches(batman("5")))
        assertTrue(entry.matches(batman("7.1")))
        assertTrue(entry.matches(batman("10")))
        assertFalse(entry.matches(batman("10.1")))
        assertFalse(entry.matches(batman("11")))
    }

    @Test
    fun testBySeriesWithOnlyStartIsOpenEnded() {
        // Given
        val entry = batmanEntry(fromIssue = "50")

        // Then
        assertFalse(entry.matches(batman("49")))
        assertTrue(entry.matches(batman("50")))
        assertTrue(entry.matches(batman("1000")))
    }

    @Test
    fun testBySeriesWithOnlyEndIncludesEverythingBefore() {
        // Given
        val entry = batmanEntry(toIssue = "3")

        // Then
        assertTrue(entry.matches(batman("0")))
        assertTrue(entry.matches(batman("½")))
        assertTrue(entry.matches(batman("3")))
        assertFalse(entry.matches(batman("4")))
    }

    @Test
    fun testBySeriesRangeIgnoresHashesAndBlankBounds() {
        // Given
        val entry = batmanEntry(fromIssue = " #2 ", toIssue = "  ")

        // Then
        assertFalse(entry.matches(batman("1")))
        assertTrue(entry.matches(batman("2")))
        assertTrue(entry.matches(batman("200")))
    }

    @Test
    fun testIsValidIssueRange() {
        // Then
        assertTrue(isValidIssueRange(null, null))
        assertTrue(isValidIssueRange("5", null))
        assertTrue(isValidIssueRange(null, "5"))
        assertTrue(isValidIssueRange("5", "5"))
        assertTrue(isValidIssueRange("5", "12"))
        assertTrue(isValidIssueRange("", "1"))
        assertFalse(isValidIssueRange("12", "5"))
        assertFalse(isValidIssueRange("#2", "1"))
    }

    @Test
    fun testDisplayNameDescribesRanges() {
        // Then
        assertEquals("Batman (2016) (DC Comics)", batmanEntry().displayName)
        assertEquals("Batman (2016) (DC Comics) · #5–#10", batmanEntry("5", "10").displayName)
        assertEquals("Batman (2016) (DC Comics) · #5", batmanEntry("5", "#5").displayName)
        assertEquals("Batman (2016) (DC Comics) · #5 onward", batmanEntry(fromIssue = "5").displayName)
        assertEquals("Batman (2016) (DC Comics) · through #10", batmanEntry(toIssue = "10").displayName)
    }

    @Test
    fun testDisplayNameDescribesExclusions() {
        // Given
        val batman = SeriesExclusion(ComicBookSeriesId(10), "Batman (2016)")
        val superman = SeriesExclusion(ComicBookSeriesId(12), "Superman (2023)")
        val flash = SeriesExclusion(ComicBookSeriesId(13), "The Flash (2023)")

        // Then
        assertEquals("DC Comics · except Batman (2016)", PullListEntry.ByPublisher("DC Comics", listOf(batman)).displayName)
        assertEquals(
            "DC Comics · except Batman (2016), Superman (2023)",
            PullListEntry.ByPublisher("DC Comics", listOf(batman, superman)).displayName,
        )
        assertEquals(
            "DC Comics · except 3 titles",
            PullListEntry.ByPublisher("DC Comics", listOf(batman, superman, flash)).displayName,
        )
    }

    @Test
    fun testPublisherNamesAreDistinctAndSorted() {
        // Given
        val entries = listOf(
            PullListEntry.ByPublisher("Marvel"),
            batmanEntry(),
            PullListEntry.ByPublisher("DC Comics"),
            PullListEntry.BySeries(ComicBookSeriesId(99), "Saga (2012)", "Image"),
        )

        // Then
        assertEquals(listOf("DC Comics", "Image", "Marvel"), entries.publisherNames().toList())
    }

    @Test
    fun testWithoutSeriesDropsItsEntriesAndExcludesItFromItsPublisher() {
        // Given
        val batmanRun = batmanEntry(fromIssue = "125")
        val wholeDc = PullListEntry.ByPublisher("DC Comics")
        val wholeMarvel = PullListEntry.ByPublisher("Marvel")
        val absolute = PullListEntry.BySeries(Fixtures.absoluteBatmanComicBookSeries.id, "Absolute Batman (2024)", "DC Comics")

        // When
        val result = listOf(batmanRun, wholeDc, wholeMarvel, absolute).withoutSeriesOf(batman1)

        // Then
        assertEquals(
            listOf(
                PullListEntry.ByPublisher("DC Comics", listOf(SeriesExclusion(Fixtures.batmanComicBookSeries.id, "Batman (2016)"))),
                wholeMarvel,
                absolute,
            ),
            result,
        )
        assertTrue(result.none { it.matches(batman1) })
        assertTrue(result.any { it.matches(absoluteBatman1) })
    }

    @Test
    fun testWithoutSeriesDoesNotExcludeTheSameSeriesTwice() {
        // Given
        val dcWithoutBatman = PullListEntry.ByPublisher("DC Comics", listOf(SeriesExclusion(Fixtures.batmanComicBookSeries.id, "Batman (2016)")))

        // When
        val result = listOf(dcWithoutBatman).withoutSeriesOf(batman1)

        // Then
        assertEquals(listOf<PullListEntry>(dcWithoutBatman), result)
    }

    @Test
    fun testWithoutPublisherDropsEverythingFromIt() {
        // Given
        val wholeMarvel = PullListEntry.ByPublisher("Marvel")

        // When
        val result = listOf(batmanEntry(), PullListEntry.ByPublisher("DC Comics"), wholeMarvel).withoutPublisherOf(batman1)

        // Then
        assertEquals(listOf<PullListEntry>(wholeMarvel), result)
    }

    @Test
    fun testKeyIsOnePerPublisher() {
        // Given
        val whole = PullListEntry.ByPublisher("DC Comics")
        val withoutBatman = PullListEntry.ByPublisher("DC Comics", listOf(SeriesExclusion(Fixtures.batmanComicBookSeries.id, "Batman (2016)")))

        // Then
        assertEquals("publisher:DC Comics", whole.key)
        assertEquals(whole.key, withoutBatman.key)
        assertNotEquals(whole.key, PullListEntry.ByPublisher("Marvel").key)
    }

    @Test
    fun testKeyIsOnePerSeriesAndRange() {
        // Then
        assertEquals("series:${Fixtures.batmanComicBookSeries.id.value}::", batmanEntry().key)
        assertEquals(batmanEntry(" #5 ", "10").key, batmanEntry("5", "#10").key)
        assertEquals(batmanEntry(fromIssue = "  ").key, batmanEntry().key)
        assertNotEquals(batmanEntry("5").key, batmanEntry("6").key)
        assertNotEquals(batmanEntry(toIssue = "5").key, batmanEntry(fromIssue = "5").key)
    }

    private fun batmanEntry(
        fromIssue: String? = null,
        toIssue: String? = null,
    ) = PullListEntry.BySeries(
        comicBookSeriesId = Fixtures.batmanComicBookSeries.id,
        seriesName = "Batman (2016)",
        publisherName = dc.name,
        fromIssue = fromIssue,
        toIssue = toIssue,
    )

    private fun batman(number: String) = Fixtures.comicBook(100, Fixtures.batmanComicBookSeries, number, publisher = dc)
}
