package com.guturner.longbox.domain.marketplace.repositories

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup

/**
 * A marketplace's live listings (FEAT-42): any marketplace API can implement this; eBay's Browse API is the
 * first. The server implements it against the marketplace and the client against the server, like the catalog.
 *
 * It returns listings only. eBay's API License Agreement (section 9.5) forbids using its content to suggest or
 * model prices, so nothing here estimates what a comic is worth; what copies sold for is a link to the
 * marketplace's own site ([ComicBookMarketplaceLinkRepository.soldListingsLink]).
 */
interface ComicBookMarketplaceRepository {
    suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings>

    /**
     * The cheapest listing of the issue from the first of [lookup]'s sellers, in priority order, who has it; null
     * when none of them does (or there are no preferred sellers).
     */
    suspend fun findPreferredListing(lookup: SellerLookup): Result<PreferredListing?>
}
