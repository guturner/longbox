package com.guturner.longbox.domain.marketplace.entities

/** A preferred seller's listing for an issue (FEAT-42): which seller, as the user wrote the name, and the listing. */
data class PreferredListing(
    val seller: String,
    val listingUrl: String,
)
