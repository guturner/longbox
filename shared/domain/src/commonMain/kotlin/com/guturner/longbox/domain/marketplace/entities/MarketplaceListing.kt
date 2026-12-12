package com.guturner.longbox.domain.marketplace.entities

/** An amount of money in minor units (cents), so prices never pick up floating-point error. */
data class Money(
    val minorUnits: Long,
    val currency: String,
) {
    /** "$4.99" for US dollars, "4.99 GBP" otherwise. */
    val display: String
        get() {
            val major = minorUnits / 100
            val minor = (minorUnits % 100).toString().padStart(2, '0')
            return if (currency == "USD") "$$major.$minor" else "$major.$minor $currency"
        }

    operator fun plus(other: Money): Money {
        require(currency == other.currency) { "Can't add $currency and ${other.currency}" }
        return Money(minorUnits + other.minorUnits, currency)
    }
}

enum class BuyingOption { BUY_IT_NOW, AUCTION, BEST_OFFER }

/** One listing for sale right now, as the marketplace shows it. Asking prices, not what anything sold for. */
data class MarketplaceListing(
    val title: String,
    val price: Money,
    /** Cheapest shipping the listing offers; null when it isn't known (calculated shipping, local pickup). */
    val shipping: Money?,
    val buyingOptions: Set<BuyingOption>,
    /** The marketplace's condition label ("Like New", "Good"), if the seller set one. */
    val condition: String?,
    /** The numeric grade the seller gave (9.4), when the listing carries one. */
    val numericGrade: Double?,
    val imageUrl: String?,
    /** The listing on the marketplace's own site; buying always happens there. */
    val listingUrl: String,
    /** The seller's username, used only to find preferred sellers' listings; never shown. */
    val sellerUsername: String? = null,
)

/** A price check's answer: live listings, plus what was and wasn't possible to filter on. */
data class MarketplaceListings(
    val listings: List<MarketplaceListing>,
    /** True when the chosen grade was matched against listings' own grades; false when sellers didn't say. */
    val gradeMatched: Boolean,
    /** When the marketplace was asked, so the screen can say how fresh the prices are. */
    val fetchedAtEpochMillis: Long,
)
