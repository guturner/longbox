package com.guturner.longbox.server.marketplace.services

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.entities.SellerNames
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.domain.marketplace.repositories.MarketplaceSellerRepository
import com.guturner.longbox.server.marketplace.persistence.PreferredSellerStore
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * Price Check, Find on eBay's preferred listing, and the account's preferred sellers (FEAT-42). [marketplace] and
 * [sellerCheck] are null when no marketplace keys are set: Price Check is then off, Find on eBay searches every
 * seller, and preferred sellers are saved without being checked.
 */
class MarketplaceService(
    private val marketplace: ComicBookMarketplaceRepository?,
    private val sellerCheck: MarketplaceSellerRepository?,
    private val store: PreferredSellerStore,
) {
    private val log = LoggerFactory.getLogger(MarketplaceService::class.java)

    suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings> = marketplace?.findListings(priceCheck) ?: Result.Failure(NOT_CONFIGURED)

    /** Null when there are no preferred sellers, no marketplace keys, or none of the sellers has the issue. */
    suspend fun findPreferredListing(
        userId: UUID,
        lookup: SellerLookup,
    ): Result<PreferredListing?> {
        val sellers = store.list(userId)
        if (marketplace == null || sellers.isEmpty()) return Result.Success(null)
        return marketplace.findPreferredListing(lookup.copy(sellers = sellers))
    }

    suspend fun preferredSellers(userId: UUID): List<String> = store.list(userId)

    /**
     * Saves [requested] as the whole list, in order: names tidied, repeats in any case dropped, and each newly added
     * name checked against the marketplace, which must show comics for sale from it. If the marketplace can't be
     * reached the name is kept unchecked, rather than blocking the save.
     */
    suspend fun savePreferredSellers(
        userId: UUID,
        requested: List<String>,
    ): Result<List<String>> {
        val sellers = requested.map { SellerNames.normalize(it) ?: return Result.Failure(badSeller(it)) }.distinctBy { it.lowercase() }
        if (sellers.size > SellerNames.MAX_SELLERS) return Result.Failure(TOO_MANY_SELLERS)

        val known = store.list(userId).map { it.lowercase() }.toSet()
        sellerCheck?.let { check ->
            sellers.filter { it.lowercase() !in known }.forEach { seller ->
                when (val sells = check.sellsComics(seller)) {
                    is Result.Success -> if (!sells.value) return Result.Failure(noComicsFrom(seller))
                    is Result.Failure -> log.warn("Couldn't check seller {} with the marketplace, so saved it unchecked: {}", seller, sells.error)
                }
            }
        }
        return Result.Success(store.replace(userId, sellers))
    }

    companion object {
        private const val MAX_NAME_SHOWN = 100

        val NOT_CONFIGURED = ApplicationError.InvalidInput("Price Check isn't set up on the server yet: it needs EBAY_CLIENT_ID and EBAY_CLIENT_SECRET.")
        val TOO_MANY_SELLERS = ApplicationError.InvalidInput("Up to ${SellerNames.MAX_SELLERS} preferred sellers.")

        fun badSeller(name: String) = ApplicationError.InvalidInput(
            "\"${name.take(MAX_NAME_SHOWN)}\" isn't an eBay username: use letters, numbers, dots, dashes and underscores.",
        )

        fun noComicsFrom(seller: String) = ApplicationError.InvalidInput(
            "eBay shows no comics for sale from \"$seller\". Check the spelling: it's the seller's username, not their store name.",
        )
    }
}
