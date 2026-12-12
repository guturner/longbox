package com.guturner.longbox.server.marketplace.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.marketplace.dtos.PreferredListingDto
import com.guturner.longbox.contract.marketplace.dtos.PreferredSellersDto
import com.guturner.longbox.contract.marketplace.mappers.MarketplaceMapper
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.ComicBookGrade
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.entities.SellerNames
import com.guturner.longbox.domain.marketplace.entities.SlabPreference
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.server.common.API_RATE_LIMIT
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.common.respondError
import com.guturner.longbox.server.common.respondOutcome
import com.guturner.longbox.server.common.userId
import com.guturner.longbox.server.marketplace.persistence.PreferredSellerStore
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.routing.route

/** Longest series name or cover text accepted; keeps junk off eBay's API. */
private const val MAX_TEXT_LENGTH = 100
private const val MAX_ISSUE_LENGTH = 10

/**
 * Live marketplace listings for a price check, and the account's preferred sellers, which Find on eBay tries
 * first (FEAT-42). [marketplace] is null when no marketplace keys are set; preferred sellers can still be edited.
 */
fun Route.marketplaceRoutes(
    marketplace: ComicBookMarketplaceRepository?,
    preferredSellers: PreferredSellerStore,
) {
    authenticate(SESSION_AUTH) {
        rateLimit(API_RATE_LIMIT) {
            route("$API_V1/marketplace") {
                get("listings") {
                    if (marketplace == null) return@get call.respondError(NOT_CONFIGURED)
                    val priceCheck = call.priceCheck() ?: return@get call.respondError(BAD_PRICE_CHECK)
                    val outcome: Result<MarketplaceListings> = marketplace.findListings(priceCheck)
                    call.respondOutcome(outcome, MarketplaceMapper::asMarketplaceListingsResponse)
                }

                // Find on eBay asks for a preferred seller's listing of an issue. Without eBay keys, or with no
                // preferred sellers, the answer is "none", and the app searches every seller.
                get("preferred-listing") {
                    val lookup = call.sellerLookup() ?: return@get call.respondError(BAD_PRICE_CHECK)
                    val sellers = preferredSellers.list(call.userId())
                    if (marketplace == null || sellers.isEmpty()) return@get call.respond(PreferredListingDto())
                    call.respondOutcome(marketplace.findPreferredListing(lookup.copy(sellers = sellers))) { listing ->
                        PreferredListingDto(listing?.seller, listing?.listingUrl)
                    }
                }

                get("preferred-sellers") {
                    call.respond(PreferredSellersDto(preferredSellers.list(call.userId())))
                }

                put("preferred-sellers") {
                    val requested = call.receive<PreferredSellersDto>().sellers
                    val sellers = requested.map { SellerNames.normalize(it) ?: return@put call.respondError(badSeller(it)) }
                        .distinctBy { it.lowercase() }
                    if (sellers.size > SellerNames.MAX_SELLERS) return@put call.respondError(TOO_MANY_SELLERS)
                    call.respond(PreferredSellersDto(preferredSellers.replace(call.userId(), sellers)))
                }
            }
        }
    }
}

private fun ApplicationCall.sellerLookup(): SellerLookup? {
    val query = request.queryParameters
    val series = query["series"]?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_TEXT_LENGTH } ?: return null
    val issue = query["issue"]?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_ISSUE_LENGTH } ?: return null
    return SellerLookup(series, issue)
}

private fun ApplicationCall.priceCheck(): PriceCheck? {
    val query = request.queryParameters
    val series = query["series"]?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_TEXT_LENGTH } ?: return null
    val issue = query["issue"]?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_ISSUE_LENGTH } ?: return null
    val printing = query["printing"]?.let { it.toIntOrNull()?.takeIf { p -> p in 1..20 } ?: return null }
    val cover = query["cover"]?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it.length <= MAX_TEXT_LENGTH) it else return null }
    val grade = query["grade"]?.let { name -> ComicBookGrade.entries.firstOrNull { it.name == name } ?: return null }
    val slab = query["slab"]?.let { name -> SlabPreference.entries.firstOrNull { it.name == name } ?: return null } ?: SlabPreference.RAW
    return PriceCheck(series, issue, printing, cover, grade, slab)
}

private val NOT_CONFIGURED = ApplicationError.InvalidInput("Price Check isn't set up on the server yet: it needs EBAY_CLIENT_ID and EBAY_CLIENT_SECRET.")
private val BAD_PRICE_CHECK = ApplicationError.InvalidInput("That search is missing the title or issue number.")
private val TOO_MANY_SELLERS = ApplicationError.InvalidInput("Up to ${SellerNames.MAX_SELLERS} preferred sellers.")

private fun badSeller(name: String) = ApplicationError.InvalidInput(
    "\"${name.take(MAX_TEXT_LENGTH)}\" isn't an eBay username: use letters, numbers, dots, dashes and underscores.",
)
