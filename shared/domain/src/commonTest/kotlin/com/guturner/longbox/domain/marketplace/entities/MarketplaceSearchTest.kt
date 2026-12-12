package com.guturner.longbox.domain.marketplace.entities

import com.guturner.longbox.domain.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals

class MarketplaceSearchTest {

    @Test
    fun testKeywordsAreTitleAndIssueWithoutTheUpc() {
        // Given: a comic the catalog has a UPC for
        val comic = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "150").copy(upc = "76194134182315011")

        // When
        val search = MarketplaceSearch.forComicBook(comic)

        // Then: sellers rarely type UPCs, and every keyword must match
        assertEquals("Batman 150", search.keywords)
    }

    @Test
    fun testCatalogPunctuationIsDropped() {
        // Given: Metron's name for the series, which eBay sellers write without the colon, dash or "&"
        val comic = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries.copy(name = "Batman & Robin: Year One – Dynamic Duos"), "5")

        // When / Then
        assertEquals("Batman Robin Year One Dynamic Duos 5", MarketplaceSearch.forComicBook(comic).keywords)
    }

    @Test
    fun testPunctuationInsideWordsStays() {
        assertEquals("Spider-Man 1/2", MarketplaceSearch.of("Spider-Man", "1/2").keywords)
        assertEquals("Ms. Marvel 1", MarketplaceSearch.of("Ms. Marvel", "1").keywords)
        assertEquals("Batman 150", MarketplaceSearch.of("  Batman  ", null, "#150").keywords)
    }
}
