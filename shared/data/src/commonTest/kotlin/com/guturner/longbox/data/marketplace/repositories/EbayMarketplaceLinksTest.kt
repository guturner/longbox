package com.guturner.longbox.data.marketplace.repositories

import com.guturner.longbox.domain.marketplace.entities.MarketplaceSearch
import io.ktor.http.Url
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EbayMarketplaceLinksTest {

    private val links = EbayMarketplaceLinks()
    private val search = MarketplaceSearch("Batman 150 76194134182315011")

    @Test
    fun testSearchLinkLooksForTheKeywordsInComics() {
        // Given / When
        val url = Url(links.searchLink(search))

        // Then
        assertEquals("www.ebay.com", url.host)
        assertEquals("/sch/i.html", url.encodedPath)
        assertEquals("Batman 150 76194134182315011", url.parameters["_nkw"])
        assertEquals("259104", url.parameters["_sacat"])
        assertNull(url.parameters["LH_Sold"], "A buying search shows what's for sale, not what sold")
    }

    @Test
    fun testSoldListingsLinkShowsCompletedSales() {
        // Given / When
        val url = Url(links.soldListingsLink(search))

        // Then
        assertEquals("1", url.parameters["LH_Sold"])
        assertEquals("1", url.parameters["LH_Complete"])
        assertEquals("Batman 150 76194134182315011", url.parameters["_nkw"])
    }

    @Test
    fun testKeywordsWithSymbolsSurviveTheRoundTrip() {
        // Given: titles carry ampersands, slashes and hashes
        val tricky = MarketplaceSearch("Batman & Robin #1/2")

        // When
        val url = Url(links.searchLink(tricky))

        // Then
        assertEquals("Batman & Robin #1/2", url.parameters["_nkw"])
    }
}
