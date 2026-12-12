package com.guturner.longbox.domain.marketplace.repositories

import com.guturner.longbox.domain.marketplace.entities.MarketplaceSearch

/**
 * Links into a marketplace's own site (FEAT-42). Any marketplace can implement this; eBay is the first.
 * They're plain web links: on a phone the marketplace's app opens them if it's installed, and a browser
 * opens them everywhere else. No API keys are involved.
 */
interface ComicBookMarketplaceLinkRepository {
    /** The marketplace's name, as shown on buttons ("Find on eBay"). */
    val name: String

    /** Listings for sale now that match [search]. */
    fun searchLink(search: MarketplaceSearch): String

    /** Listings that matching copies actually sold for, on the marketplace's own site. */
    fun soldListingsLink(search: MarketplaceSearch): String
}
