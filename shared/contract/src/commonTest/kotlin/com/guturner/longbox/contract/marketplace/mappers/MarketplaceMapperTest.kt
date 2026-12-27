package com.guturner.longbox.contract.marketplace.mappers

import com.guturner.longbox.domain.marketplace.entities.BuyingOption
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListing
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.Money
import kotlin.test.Test
import kotlin.test.assertEquals

class MarketplaceMapperTest {

    @Test
    fun testShippingThatIsntKnownStaysUnknownRatherThanFree() {
        // Given
        val listing =
            MarketplaceListing("Batman #1", Money(500, "USD"), Money(0, "USD"), setOf(BuyingOption.AUCTION), null, null, null, "https://www.ebay.com/itm/1")
        val listings = MarketplaceListings(listOf(listing, listing.copy(shipping = null)), gradeMatched = true, fetchedAtEpochMillis = 1)

        // When / Then
        assertEquals(listings, MarketplaceMapper.asMarketplaceListings(MarketplaceMapper.asMarketplaceListingsResponse(listings)))
    }
}
