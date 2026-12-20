package com.guturner.longbox.data.marketplace.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.marketplace.dtos.MarketplaceListingsResponse
import com.guturner.longbox.contract.marketplace.dtos.PreferredListingDto
import com.guturner.longbox.contract.marketplace.mappers.MarketplaceMapper
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.map
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import io.ktor.client.request.parameter
import io.ktor.http.takeFrom

/** Price checks through the Longbox server, which holds the eBay keys (FEAT-42). Live listings need a connection. */
class LongboxApiMarketplaceRepository(private val apiClient: LongboxApiClient) : ComicBookMarketplaceRepository {
    override suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings> = apiClient.get<MarketplaceListingsResponse> {
        url.takeFrom("$API_V1/marketplace/listings")
        parameter("series", priceCheck.seriesName)
        parameter("issue", priceCheck.issueNumber)
        priceCheck.printing?.let { parameter("printing", it) }
        priceCheck.cover?.takeIf { it.isNotBlank() }?.let { parameter("cover", it) }
        priceCheck.grade?.let { parameter("grade", it.name) }
        parameter("slab", priceCheck.slab.name)
    }.map(MarketplaceMapper::asMarketplaceListings)

    /** The server knows the account's preferred sellers, so only the issue is sent. */
    override suspend fun findPreferredListing(lookup: SellerLookup): Result<PreferredListing?> = apiClient.get<PreferredListingDto> {
        url.takeFrom("$API_V1/marketplace/preferred-listing")
        parameter("series", lookup.seriesName)
        parameter("issue", lookup.issueNumber)
    }.map { dto ->
        val seller = dto.seller
        // Only the marketplace's own https links are opened.
        val url = dto.listingUrl?.takeIf { it.startsWith("https://") }
        if (seller != null && url != null) PreferredListing(seller, url) else null
    }
}
