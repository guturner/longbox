package com.guturner.longbox.server.marketplace.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.marketplace.dtos.PreferredListingDto
import com.guturner.longbox.contract.marketplace.dtos.PreferredSellersDto
import com.guturner.longbox.contract.marketplace.mappers.MarketplaceMapper
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.marketplace.entities.ComicBookGrade
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.entities.SlabPreference
import com.guturner.longbox.server.common.API_RATE_LIMIT
import com.guturner.longbox.server.common.SESSION_AUTH
import com.guturner.longbox.server.common.respondError
import com.guturner.longbox.server.common.respondOutcome
import com.guturner.longbox.server.common.userId
import com.guturner.longbox.server.marketplace.services.MarketplaceService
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
 * first (FEAT-42). [marketplace] works without marketplace keys too: Price Check is off, everything else answers.
 */
fun Route.marketplaceRoutes(marketplace: MarketplaceService) {
    authenticate(SESSION_AUTH) {
        rateLimit(API_RATE_LIMIT) {
            route("$API_V1/marketplace") {
                get("listings") {
                    val priceCheck = call.priceCheck() ?: return@get call.respondError(BAD_PRICE_CHECK)
                    call.respondOutcome(marketplace.findListings(priceCheck), MarketplaceMapper::asMarketplaceListingsResponse)
                }

                // Find on eBay asks for a preferred seller's listing of an issue. Without eBay keys, or with no
                // preferred sellers, the answer is "none", and the app searches every seller.
                get("preferred-listing") {
                    val lookup = call.sellerLookup() ?: return@get call.respondError(BAD_PRICE_CHECK)
                    call.respondOutcome(marketplace.findPreferredListing(call.userId(), lookup)) { listing ->
                        PreferredListingDto(listing?.seller, listing?.listingUrl)
                    }
                }

                get("preferred-sellers") {
                    call.respond(PreferredSellersDto(marketplace.preferredSellers(call.userId())))
                }

                put("preferred-sellers") {
                    val requested = call.receive<PreferredSellersDto>().sellers
                    call.respondOutcome(marketplace.savePreferredSellers(call.userId(), requested)) { PreferredSellersDto(it) }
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

private val BAD_PRICE_CHECK = ApplicationError.InvalidInput("That search is missing the title or issue number.")
