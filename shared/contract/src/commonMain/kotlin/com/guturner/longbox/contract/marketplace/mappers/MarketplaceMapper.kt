package com.guturner.longbox.contract.marketplace.mappers

import com.guturner.longbox.contract.marketplace.dtos.MarketplaceListingDto
import com.guturner.longbox.contract.marketplace.dtos.MarketplaceListingsResponse
import com.guturner.longbox.contract.marketplace.dtos.MoneyDto
import com.guturner.longbox.domain.marketplace.entities.BuyingOption
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListing
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.Money

object MarketplaceMapper {
    fun asMarketplaceListingsResponse(listings: MarketplaceListings) = MarketplaceListingsResponse(
        listings = listings.listings.map(::asMarketplaceListingDto),
        gradeMatched = listings.gradeMatched,
        fetchedAtEpochMillis = listings.fetchedAtEpochMillis,
    )

    fun asMarketplaceListings(response: MarketplaceListingsResponse) = MarketplaceListings(
        listings = response.listings.map(::asMarketplaceListing),
        gradeMatched = response.gradeMatched,
        fetchedAtEpochMillis = response.fetchedAtEpochMillis,
    )

    fun asMarketplaceListingDto(listing: MarketplaceListing) = MarketplaceListingDto(
        title = listing.title,
        price = asMoneyDto(listing.price),
        shipping = listing.shipping?.let(::asMoneyDto),
        buyingOptions = listing.buyingOptions.map { it.name }.sorted(),
        condition = listing.condition,
        numericGrade = listing.numericGrade,
        imageUrl = listing.imageUrl,
        listingUrl = listing.listingUrl,
    )

    fun asMarketplaceListing(dto: MarketplaceListingDto) = MarketplaceListing(
        title = dto.title,
        price = asMoney(dto.price),
        shipping = dto.shipping?.let(::asMoney),
        buyingOptions = dto.buyingOptions.mapNotNull { name -> BuyingOption.entries.firstOrNull { it.name == name } }.toSet(),
        condition = dto.condition,
        numericGrade = dto.numericGrade,
        imageUrl = dto.imageUrl,
        listingUrl = dto.listingUrl,
    )

    private fun asMoneyDto(money: Money) = MoneyDto(money.minorUnits, money.currency)

    private fun asMoney(dto: MoneyDto) = Money(dto.minorUnits, dto.currency)
}
