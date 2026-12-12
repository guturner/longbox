package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.ListingFilters
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListing
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.domain.marketplace.repositories.MarketplaceSellerRepository
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbaySearchResponse
import com.guturner.longbox.server.marketplace.clients.ebay.mappers.EbayMapper
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Price checks against eBay's live listings (FEAT-42):
 *  1. the keywords, asking eBay which Grade values sellers used across the matches when a grade is chosen;
 *  2. with a grade chosen, the same search narrowed to the Grade values in the grade's band.
 * If sellers didn't tag grades, grades written in titles ("CGC 9.4") are used, and failing that the listings come
 * back unfiltered with [MarketplaceListings.gradeMatched] false.
 *
 * It also finds a preferred seller's listing of an issue, for Find on eBay ([findPreferredListing]): one call
 * limited to those sellers however many there are, since eBay says who listed each item.
 *
 * Results are held in memory for [cacheFor] only and never written to the database: eBay's API License
 * Agreement allows listing data at most six hours older than eBay's own site and no copies kept beyond need.
 */
class EbayMarketplace(
    private val browse: EbaySearch,
    private val now: () -> Instant = Instant::now,
    private val cacheFor: Duration = Duration.ofHours(1),
) : ComicBookMarketplaceRepository,
    MarketplaceSellerRepository {

    private val cache = ConcurrentHashMap<PriceCheck, MarketplaceListings>()
    private val log = LoggerFactory.getLogger(EbayMarketplace::class.java)
    private val sellerCache = ConcurrentHashMap<SellerLookup, Pair<Long, PreferredListing?>>()

    /** One call: the seller's listings across the Comics category, with no keywords. Not cached; it runs when a seller is added. */
    override suspend fun sellsComics(seller: String): Result<Boolean> =
        when (val found = browse.search(keywords = "", withAspects = false, sellers = listOf(seller))) {
            is Result.Failure -> found
            is Result.Success -> Result.Success(found.value.itemSummaries.isNotEmpty())
        }

    override suspend fun findPreferredListing(lookup: SellerLookup): Result<PreferredListing?> {
        if (lookup.sellers.isEmpty()) return Result.Success(null)
        val nowMillis = now().toEpochMilli()
        sellerCache.entries.removeIf { nowMillis - it.value.first > cacheFor.toMillis() }
        sellerCache[lookup]?.let { return Result.Success(it.second) }

        val priceCheck = lookup.asPriceCheck
        val found = when (val response = browse.search(priceCheck.search.keywords, withAspects = false, sellers = lookup.sellers)) {
            is Result.Failure -> return response
            is Result.Success -> ListingFilters.matching(listingsOf(response.value), priceCheck)
        }
        val listing = lookup.sellers.firstNotNullOfOrNull { seller ->
            cheapestFirst(found.filter { it.sellerUsername.equals(seller, ignoreCase = true) }).firstOrNull()
                ?.let { PreferredListing(seller, it.listingUrl) }
        }
        // Says who was picked, or why nobody was, so a surprising answer can be checked against eBay.
        log.info(
            "Preferred seller lookup for \"{}\": {} matching listings from preferred sellers; picked {}",
            priceCheck.search.keywords,
            found.size,
            listing?.seller ?: "nobody",
        )
        sellerCache[lookup] = nowMillis to listing
        return Result.Success(listing)
    }

    override suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings> {
        val nowMillis = now().toEpochMilli()
        cache.entries.removeIf { nowMillis - it.value.fetchedAtEpochMillis > cacheFor.toMillis() }
        cache[priceCheck]?.let { return Result.Success(it) }

        val keywords = priceCheck.search.keywords
        val grade = priceCheck.grade
        val broad = when (val first = browse.search(keywords, withAspects = grade != null)) {
            is Result.Failure -> return first
            is Result.Success -> first.value
        }
        // How a chosen grade is applied: through sellers' Grade values when they tagged them, else titles.
        val taggedGrades = grade?.let { ListingFilters.gradeAspectValues(it, gradeValues(broad)) }.orEmpty()
        val aspectFilter = if (taggedGrades.isEmpty()) emptyMap() else mapOf(GRADE_ASPECT to taggedGrades)
        val inGradeByTitle: (MarketplaceListing) -> Boolean = { listing -> grade == null || listing.numericGrade?.let { it in grade } == true }

        val (listings, gradeMatched) = when {
            grade == null -> listingsOf(broad) to false

            aspectFilter.isNotEmpty() -> when (val narrowed = browse.search(keywords, withAspects = false, aspectFilter = aspectFilter)) {
                is Result.Failure -> return narrowed
                is Result.Success -> listingsOf(narrowed.value) to true
            }

            else -> {
                val byTitle = listingsOf(broad).filter(inGradeByTitle)
                if (byTitle.isNotEmpty()) byTitle to true else listingsOf(broad) to false
            }
        }

        val answer = MarketplaceListings(
            listings = cheapestFirst(ListingFilters.matching(listings, priceCheck)).take(MAX_LISTINGS),
            gradeMatched = gradeMatched,
            fetchedAtEpochMillis = nowMillis,
        )
        cache[priceCheck] = answer
        return Result.Success(answer)
    }

    private fun cheapestFirst(listings: List<MarketplaceListing>) = listings.sortedBy { it.price.minorUnits + (it.shipping?.minorUnits ?: 0) }

    private fun listingsOf(response: EbaySearchResponse): List<MarketplaceListing> = response.itemSummaries.mapNotNull(EbayMapper::asListing)

    private fun gradeValues(response: EbaySearchResponse): List<String> = response.refinement?.aspectDistributions.orEmpty()
        .firstOrNull { it.localizedAspectName.equals(GRADE_ASPECT, ignoreCase = true) }
        ?.aspectValueDistributions.orEmpty()
        .mapNotNull { it.localizedAspectValue }

    private companion object {
        const val GRADE_ASPECT = "Grade"
        const val MAX_LISTINGS = 50
    }
}
