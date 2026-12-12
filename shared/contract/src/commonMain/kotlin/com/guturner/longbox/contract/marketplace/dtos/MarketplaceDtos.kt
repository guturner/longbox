package com.guturner.longbox.contract.marketplace.dtos

import kotlinx.serialization.Serializable

/** `GET /api/v1/marketplace/listings?series=&issue=&printing=&cover=&grade=&slab=&seller=…` (FEAT-42) */
@Serializable
data class MarketplaceListingsResponse(
    val listings: List<MarketplaceListingDto>,
    val gradeMatched: Boolean,
    val fetchedAtEpochMillis: Long,
)

@Serializable
data class MarketplaceListingDto(
    val title: String,
    val price: MoneyDto,
    val shipping: MoneyDto? = null,
    /** BUY_IT_NOW, AUCTION, BEST_OFFER; unknown names are skipped. */
    val buyingOptions: List<String> = emptyList(),
    val condition: String? = null,
    val numericGrade: Double? = null,
    val imageUrl: String? = null,
    val listingUrl: String,
)

@Serializable
data class MoneyDto(
    val minorUnits: Long,
    val currency: String,
)

/** `GET` and `PUT /api/v1/marketplace/preferred-sellers`: the account's preferred eBay sellers, in order (FEAT-42). */
@Serializable
data class PreferredSellersDto(val sellers: List<String>)

/**
 * `GET /api/v1/marketplace/preferred-listing?series=&issue=`: the cheapest listing from the first preferred seller
 * with the issue, or nulls when none has it (FEAT-42).
 */
@Serializable
data class PreferredListingDto(
    val seller: String? = null,
    val listingUrl: String? = null,
)
