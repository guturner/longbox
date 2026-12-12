package com.guturner.longbox.domain.marketplace.entities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListingFiltersTest {

    @Test
    fun testIssueNumberMatchesWholeNumbersOnly() {
        assertTrue(ListingFilters.mentionsIssue("Batman #1 DC 2016", "1"))
        assertTrue(ListingFilters.mentionsIssue("Batman 1 CGC 9.8", "1"))
        assertFalse(ListingFilters.mentionsIssue("Batman #10 DC", "1"))
        assertFalse(ListingFilters.mentionsIssue("Batman #100", "1"))
        assertFalse(ListingFilters.mentionsIssue("Batman 2016 #5", "16"), "A year isn't an issue number")
        assertFalse(ListingFilters.mentionsIssue("Batman #2 CGC 9.8", "8"), "A grade isn't an issue number")
    }

    @Test
    fun testPrintingInTitle() {
        assertEquals(1, ListingFilters.printingInTitle("Batman #150 Cover A"))
        assertEquals(2, ListingFilters.printingInTitle("Batman #150 2nd Printing"))
        assertEquals(3, ListingFilters.printingInTitle("Batman #150 Third Print variant"))
        assertEquals(4, ListingFilters.printingInTitle("Batman #150 4th ptg"))
    }

    @Test
    fun testSlabbedAndGradeInTitle() {
        assertTrue(ListingFilters.isSlabbed("Batman #150 CGC 9.8 White Pages"))
        assertTrue(ListingFilters.isSlabbed("Batman #150 cbcs 9.4"))
        assertFalse(ListingFilters.isSlabbed("Batman #150 NM raw"))
        assertEquals(9.8, ListingFilters.gradeInTitle("Batman #150 CGC 9.8"))
        assertEquals(10.0, ListingFilters.gradeInTitle("Batman #1 CGC 10.0"))
        assertNull(ListingFilters.gradeInTitle("Batman #150 NM"))
    }

    @Test
    fun testGradeAspectValuesFallInTheGradesBand() {
        // Given: the shapes eBay's Grade item specific takes
        val values = listOf("9.8 Near Mint/Mint", "9.4 Near Mint", "Very Fine Grade 8.5", "6.0 Fine", "Ungraded", "9.2 {odd}")

        // When / Then
        assertEquals(listOf("9.8 Near Mint/Mint", "9.4 Near Mint"), ListingFilters.gradeAspectValues(ComicBookGrade.NEAR_MINT, values))
        assertEquals(listOf("Very Fine Grade 8.5"), ListingFilters.gradeAspectValues(ComicBookGrade.VERY_FINE, values))
        assertEquals(listOf("6.0 Fine"), ListingFilters.gradeAspectValues(ComicBookGrade.FINE, values))
    }

    @Test
    fun testEveryPointOnTheTenPointScaleHasExactlyOneGrade() {
        // Given: CGC's scale
        val scale = listOf(10.0, 9.9, 9.8, 9.6, 9.4, 9.2, 9.0, 8.5, 8.0, 7.5, 7.0, 6.5, 6.0, 5.5, 5.0, 4.5, 4.0, 3.5, 3.0, 2.5, 2.0, 1.8, 1.5, 1.0, 0.5)

        // When / Then
        scale.forEach { point -> assertEquals(1, ComicBookGrade.entries.count { point in it }, "$point") }
        assertEquals(ComicBookGrade.NEAR_MINT, ComicBookGrade.forNumeric(9.4))
        assertEquals(ComicBookGrade.FAIR, ComicBookGrade.forNumeric(1.5))
    }

    @Test
    fun testMoneyDisplay() {
        assertEquals("$4.99", Money(499, "USD").display)
        assertEquals("$12.05", (Money(1_000, "USD") + Money(205, "USD")).display)
        assertEquals("3.50 GBP", Money(350, "GBP").display)
    }

    @Test
    fun testPriceCheckSearchLeavesUpcOutAndAddsCover() {
        assertEquals("Batman 150", PriceCheck("Batman", "150", printing = 2).search.keywords)
        assertEquals("Batman 150 Cover B", PriceCheck("Batman", "150", cover = "Cover B").search.keywords)
    }
}
