package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WeeklyReleasesTest {

    private val batman2 = Fixtures.comicBook(11, Fixtures.batmanComicBookSeries, "2")
    private val batman1 = Fixtures.comicBook(10, Fixtures.batmanComicBookSeries, "1")
    private val xMen1 = Fixtures.comicBook(20, Fixtures.xMenComicBookSeries, "1", publisher = Fixtures.marvelComicBookPublisher)

    @Test
    fun testRecordKeepsReleaseOrderAcrossPublishers() {
        // Given
        val start = WeeklyReleases(pending = setOf("DC Comics", "Marvel"))

        // When: Marvel answers before DC
        val result = start
            .record("Marvel", Result.Success(listOf(xMen1)))
            .record("DC Comics", Result.Success(listOf(batman2, batman1)))

        // Then: publisher, then series, then issue, whatever order they arrived in
        assertEquals(listOf(batman1, batman2, xMen1), result.comicBooks)
        assertTrue(result.isComplete)
    }

    @Test
    fun testRecordIgnoresBooksFromOtherPublishers() {
        // Given / When: a loose match on Metron's side returns another publisher's book
        val result = WeeklyReleases(pending = setOf("Marvel")).record("Marvel", Result.Success(listOf(xMen1, batman1)))

        // Then
        assertEquals(listOf(xMen1), result.comicBooks)
    }

    @Test
    fun testRecordFailureLeavesLoadedBooksAlone() {
        // Given
        val start = WeeklyReleases(pending = setOf("DC Comics", "Marvel")).record("DC Comics", Result.Success(listOf(batman1)))

        // When
        val result = start.record("Marvel", Result.Failure(ApplicationError.Offline))

        // Then
        assertEquals(listOf(batman1), result.comicBooks)
        assertEquals(setOf("DC Comics"), result.loaded)
        assertEquals(setOf("Marvel"), result.failures.keys)
        assertFalse("Marvel" in result.pending)
    }
}
