package com.guturner.longbox.domain.marketplace.usecases

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.MarketplaceSearch
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceLinkRepository
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class FindOnMarketplaceUseCaseTest {

    private var answer: Result<PreferredListing?> = Result.Success(PreferredListing("tfaw", "https://www.ebay.com/itm/42"))
    private val lookups = mutableListOf<SellerLookup>()

    private val repository = object : ComicBookMarketplaceRepository {
        override suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings> = error("not needed")
        override suspend fun findPreferredListing(lookup: SellerLookup): Result<PreferredListing?> {
            lookups += lookup
            return answer
        }
    }

    private val links = object : ComicBookMarketplaceLinkRepository {
        override val name = "eBay"
        override fun searchLink(search: MarketplaceSearch) = "search:${search.keywords}"
        override fun soldListingsLink(search: MarketplaceSearch) = error("not needed")
    }

    private val useCase = FindOnMarketplaceUseCase(repository, links)
    private val batman150 = Fixtures.comicBook(1, Fixtures.batmanComicBookSeries, "150")

    @Test
    fun testOpensThePreferredSellersListing() = runTest {
        // Given / When
        val link = useCase(batman150)

        // Then: straight to the item, since the eBay app drops seller filters from search links
        assertEquals("https://www.ebay.com/itm/42", link)
        assertEquals(listOf(SellerLookup("Batman", "150")), lookups)
    }

    @Test
    fun testSearchesEverySellerWhenNoPreferredSellerHasIt() = runTest {
        // Given
        answer = Result.Success(null)

        // When / Then
        assertEquals("search:Batman 150", useCase(batman150))
    }

    @Test
    fun testALookupFailureStillFindsTheIssue() = runTest {
        // Given: roaming without Tailscale
        answer = Result.Failure(ApplicationError.Offline)

        // When / Then: Find on eBay still works, just without the preferred sellers
        assertEquals("search:Batman 150", useCase(batman150))
    }
}
