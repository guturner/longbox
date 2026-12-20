package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.Fixtures.batmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.comicBook
import com.guturner.longbox.domain.Fixtures.comicBookCollectionEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComicBookAliasTest {

    private val batmanOne = comicBook(1, batmanComicBookSeries, "1")

    @Test
    fun testTrimmedDropsSpacesAndBlankParts() {
        // When
        val trimmed = ComicBookAlias("  Batman: Rebirth ", "   ").trimmed()

        // Then
        assertEquals(ComicBookAlias("Batman: Rebirth", null), trimmed)
    }

    @Test
    fun testTrimmedDropsPartsTheSameAsTheCatalogs() {
        // When: the same title and number the catalog already gives, as an arc's alias the same as its name is
        val trimmed = ComicBookAlias(" Batman ", "1").trimmed(batmanOne)

        // Then
        assertTrue(trimmed.isEmpty)
        assertEquals(ComicBookAlias.NONE, trimmed)
    }

    @Test
    fun testTrimmedKeepsPartsThatDiffer() {
        // When
        val trimmed = ComicBookAlias("Batman", "0.5").trimmed(batmanOne)

        // Then: the title matches the catalog's, the number doesn't
        assertEquals(ComicBookAlias(null, "0.5"), trimmed)
        assertFalse(trimmed.isEmpty)
    }

    @Test
    fun testProblemRefusesATitleTooLong() {
        // Given
        val alias = ComicBookAlias("x".repeat(ComicBookAlias.MAX_LENGTH + 1))

        // When / Then
        assertEquals("Title aliases are up to 100 characters.", alias.problem)
        assertNull(ComicBookAlias("x".repeat(ComicBookAlias.MAX_LENGTH)).problem)
    }

    @Test
    fun testProblemRefusesAnIssueNumberTooLong() {
        // Given
        val alias = ComicBookAlias(issueNumber = "1".repeat(ComicBookAlias.MAX_ISSUE_NUMBER_LENGTH + 1))

        // When / Then
        assertEquals("Issue number aliases are up to 20 characters.", alias.problem)
    }

    @Test
    fun testProblemCountsTheTrimmedLength() {
        // Given: spaces around it don't count
        val alias = ComicBookAlias("  " + "x".repeat(ComicBookAlias.MAX_LENGTH) + "  ")

        // When / Then
        assertNull(alias.problem)
    }

    @Test
    fun testAnEntrySortsByItsAliasElseTheCatalogs() {
        // Given
        val plain = comicBookCollectionEntry(batmanOne, addedAtMillis = 1)
        val aliased = plain.copy(alias = ComicBookAlias("Detective", "0"))
        val titleOnly = plain.copy(alias = ComicBookAlias(title = "Detective"))

        // When / Then
        assertEquals("Batman", plain.aliasedTitle)
        assertEquals(ComicBookIssueNumber("1"), plain.aliasedIssueNumber)
        assertEquals("Detective", aliased.aliasedTitle)
        assertEquals(ComicBookIssueNumber("0"), aliased.aliasedIssueNumber)
        assertEquals(ComicBookIssueNumber("1"), titleOnly.aliasedIssueNumber)
    }

    @Test
    fun testAnUnresolvedEntryHasNothingToSortBy() {
        // Given: an alias can't stand in for a comic the catalog doesn't know yet
        val entry = comicBookCollectionEntry(null, addedAtMillis = 1).copy(alias = ComicBookAlias("Detective", "0"))

        // When / Then
        assertNull(entry.aliasedTitle)
        assertNull(entry.aliasedIssueNumber)
    }
}
