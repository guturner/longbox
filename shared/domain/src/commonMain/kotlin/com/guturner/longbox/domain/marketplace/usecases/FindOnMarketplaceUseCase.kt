package com.guturner.longbox.domain.marketplace.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.MarketplaceSearch
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceLinkRepository
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository

/**
 * Find on eBay from the pull list (FEAT-42): the listing of the first of the account's preferred sellers (in
 * priority order) who has the comic, opened straight to the item page. When none does, or the lookup can't be
 * made (offline, no marketplace keys on the server), it's the search across every seller.
 *
 * A listing rather than a search filtered to the seller, because the eBay app drops a seller filter from links.
 */
class FindOnMarketplaceUseCase(
    private val comicBookMarketplaceRepository: ComicBookMarketplaceRepository,
    private val comicBookMarketplaceLinks: ComicBookMarketplaceLinkRepository,
) {
    suspend operator fun invoke(comicBook: ComicBook): String {
        val lookup = SellerLookup(comicBook.series.name, comicBook.issueNumber.raw)
        val listing = (comicBookMarketplaceRepository.findPreferredListing(lookup) as? Result.Success)?.value
        return listing?.listingUrl ?: comicBookMarketplaceLinks.searchLink(MarketplaceSearch.forComicBook(comicBook))
    }
}
