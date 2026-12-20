package com.guturner.longbox.data.marketplace.repositories

import com.guturner.longbox.domain.marketplace.entities.MarketplaceSearch
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceLinkRepository
import io.ktor.http.ParametersBuilder
import io.ktor.http.URLBuilder

/** eBay search links (FEAT-42). ebay.com links open in the eBay app on Android when it's installed. */
class EbayMarketplaceLinks : ComicBookMarketplaceLinkRepository {
    override val name: String = "eBay"

    override fun searchLink(search: MarketplaceSearch): String = link(search)

    override fun soldListingsLink(search: MarketplaceSearch): String = link(search) {
        append("LH_Sold", "1")
        append("LH_Complete", "1")
    }

    private fun link(
        search: MarketplaceSearch,
        extra: ParametersBuilder.() -> Unit = {},
    ): String = URLBuilder(SEARCH_URL).apply {
        parameters.append("_nkw", search.keywords)
        parameters.append("_sacat", COMICS_CATEGORY_ID)
        parameters.extra()
    }.buildString()

    internal companion object {
        const val SEARCH_URL = "https://www.ebay.com/sch/i.html"

        /** eBay's "Comics & Graphic Novels" category, so a search for "Saga 1" doesn't turn up movie posters. */
        const val COMICS_CATEGORY_ID = "259104"
    }
}
