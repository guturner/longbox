package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.BuyingOption
import com.guturner.longbox.domain.marketplace.entities.ComicBookGrade
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.Money
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.entities.SlabPreference
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayAmount
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayAspectDistribution
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayAspectValue
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayImage
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayItemSummary
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayRefinement
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbaySearchResponse
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbaySeller
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayShippingOption
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EbayMarketplaceTest {

    /** [answer] stays last, so `Search { ... }` passes its trailing lambda to it. */
    private class Search(
        /** What a search limited to preferred sellers returns. */
        var sellersAnswer: (Map<String, List<String>>) -> EbaySearchResponse = { EbaySearchResponse() },
        var answer: (Map<String, List<String>>) -> EbaySearchResponse,
    ) : EbaySearch {
        /** Whether eBay fails the search with this aspect filter. */
        var failWhen: (Map<String, List<String>>) -> Boolean = { false }
        val calls = mutableListOf<Triple<String, Boolean, Map<String, List<String>>>>()
        val sellerCalls = mutableListOf<Pair<Collection<String>, Map<String, List<String>>>>()
        val sellerKeywords = mutableListOf<String>()
        override suspend fun search(
            keywords: String,
            withAspects: Boolean,
            aspectFilter: Map<String, List<String>>,
            sellers: Collection<String>,
        ): Result<EbaySearchResponse> {
            if (failWhen(aspectFilter)) return Result.Failure(EbayErrors.unreachable())
            if (sellers.isNotEmpty()) {
                sellerCalls += sellers to aspectFilter
                sellerKeywords += keywords
                return Result.Success(sellersAnswer(aspectFilter))
            }
            calls += Triple(keywords, withAspects, aspectFilter)
            return Result.Success(answer(aspectFilter))
        }
    }

    private var now = Instant.parse("2026-12-11T12:00:00Z")

    private fun item(
        title: String,
        price: String,
        shipping: String? = null,
        seller: String? = null,
    ) = EbayItemSummary(
        title = title,
        price = EbayAmount(price, "USD"),
        shippingOptions = listOfNotNull(shipping?.let { EbayShippingOption(EbayAmount(it, "USD")) }),
        buyingOptions = listOf("FIXED_PRICE"),
        itemWebUrl = "https://www.ebay.com/itm/${title.hashCode()}",
        seller = seller?.let { EbaySeller(it) },
    )

    private fun gradeAspect(vararg values: String) = EbayRefinement(listOf(EbayAspectDistribution("Grade", values.map { EbayAspectValue(it) })))

    private suspend fun EbayMarketplace.check(priceCheck: PriceCheck): MarketplaceListings =
        assertIs<Result.Success<MarketplaceListings>>(findListings(priceCheck)).value

    @Test
    fun testListingsAreTheIssueOnlyCheapestFirst() = runTest {
        // Given: a loose keyword match, as eBay gives
        val search = Search {
            EbaySearchResponse(
                listOf(
                    item("Batman #150 DC 2024 NM", "9.99", shipping = "4.00"),
                    item("Batman #150 Cover A", "6.00", shipping = "5.00"),
                    item("Batman #1500 Lot of comics", "1.00"),
                    item("Batman #15 1st print", "3.00"),
                ),
            )
        }

        // When
        val result = EbayMarketplace(search, now = { now }).check(PriceCheck("Batman", "150"))

        // Then: #15 and the lot are gone, cheapest total first
        assertEquals(listOf("Batman #150 Cover A", "Batman #150 DC 2024 NM"), result.listings.map { it.title })
        assertEquals(1, search.calls.size, "No grade chosen: one Browse call")
        assertFalse(search.calls.single().second, "Aspect counts are only fetched when a grade needs them")
    }

    @Test
    fun testGradeIsMatchedThroughSellersGradeValues() = runTest {
        // Given: sellers tagged grades, and a grade is chosen
        val search = Search { filter ->
            if (filter.isEmpty()) {
                EbaySearchResponse(listOf(item("Batman #150", "5.00")), gradeAspect("9.8 Near Mint/Mint", "9.4 Near Mint", "8.0 Very Fine", "Ungraded"))
            } else {
                EbaySearchResponse(listOf(item("Batman #150 CGC 9.4", "60.00")))
            }
        }

        // When
        val result = EbayMarketplace(search, now = { now }).check(PriceCheck("Batman", "150", grade = ComicBookGrade.NEAR_MINT, slab = SlabPreference.SLABBED))

        // Then: the second call asks for only the Near Mint band's values
        assertEquals(mapOf("Grade" to listOf("9.8 Near Mint/Mint", "9.4 Near Mint")), search.calls[1].third)
        assertEquals(listOf("Batman #150 CGC 9.4"), result.listings.map { it.title })
        assertTrue(result.gradeMatched)
        assertEquals(2, search.calls.size)
    }

    @Test
    fun testGradeFallsBackToTitlesWhenSellersDidntTagIt() = runTest {
        // Given: no Grade item specific, but grades written in titles
        val search = Search {
            EbaySearchResponse(listOf(item("Batman #150 CGC 9.6", "80.00"), item("Batman #150 CGC 6.0", "20.00"), item("Batman #150", "5.00")))
        }

        // When
        val result = EbayMarketplace(search, now = { now }).check(PriceCheck("Batman", "150", grade = ComicBookGrade.NEAR_MINT, slab = SlabPreference.SLABBED))

        // Then
        assertEquals(listOf("Batman #150 CGC 9.6"), result.listings.map { it.title })
        assertTrue(result.gradeMatched)
        assertEquals(1, search.calls.size)
    }

    @Test
    fun testUngradedListingsComeBackUnmatchedWhenNothingSaysAGrade() = runTest {
        // Given
        val search = Search { EbaySearchResponse(listOf(item("Batman #150", "5.00"))) }

        // When
        val result = EbayMarketplace(search, now = { now }).check(PriceCheck("Batman", "150", grade = ComicBookGrade.FINE))

        // Then: shown, but the screen is told the grade wasn't applied
        assertEquals(1, result.listings.size)
        assertFalse(result.gradeMatched)
    }

    @Test
    fun testSlabPreferenceAndPrinting() = runTest {
        // Given
        val search = Search {
            EbaySearchResponse(
                listOf(item("Batman #150 CGC 9.8", "90.00"), item("Batman #150 raw", "6.00"), item("Batman #150 2nd Printing", "4.00")),
            )
        }
        val marketplace = EbayMarketplace(search, now = { now })

        // When / Then
        assertEquals(listOf("Batman #150 raw"), marketplace.check(PriceCheck("Batman", "150", slab = SlabPreference.RAW)).listings.map { it.title })
        assertEquals(listOf("Batman #150 CGC 9.8"), marketplace.check(PriceCheck("Batman", "150", slab = SlabPreference.SLABBED)).listings.map { it.title })
        assertEquals(listOf("Batman #150 2nd Printing"), marketplace.check(PriceCheck("Batman", "150", printing = 2)).listings.map { it.title })
    }

    @Test
    fun testFirstPreferredSellerWithTheIssueIsFound() = runTest {
        // Given: tfaw ranks first but only has #15; mycomicshop has #150 twice
        val cheaper = item("Batman #150 cover A", "4.99", seller = "MyComicShop")
        val search = Search(
            answer = { EbaySearchResponse() },
            sellersAnswer = {
                EbaySearchResponse(listOf(item("Batman #15", "2.00", seller = "tfaw"), item("Batman #150", "9.99", seller = "mycomicshop"), cheaper))
            },
        )

        // When
        val listing = EbayMarketplace(search, now = { now }).findPreferredListing(SellerLookup("Batman", "150", listOf("tfaw", "mycomicshop")))

        // Then: their cheapest copy, named as the user wrote it, from one call limited to their sellers
        assertEquals(Result.Success(PreferredListing("mycomicshop", cheaper.itemWebUrl!!)), listing)
        assertEquals(listOf(listOf("tfaw", "mycomicshop")), search.sellerCalls.map { it.first.toList() })
        assertTrue(search.calls.isEmpty(), "Nobody else's listings are fetched")
    }

    @Test
    fun testHigherPrioritySellerWinsEvenWhenPricier() = runTest {
        // Given: both have it
        val search = Search(
            answer = { EbaySearchResponse() },
            sellersAnswer = {
                EbaySearchResponse(listOf(item("Batman #150 a", "4.00", seller = "mycomicshop"), item("Batman #150 b", "12.00", seller = "tfaw")))
            },
        )

        // When
        val listing = EbayMarketplace(search, now = { now }).findPreferredListing(SellerLookup("Batman", "150", listOf("tfaw", "mycomicshop")))

        // Then
        assertEquals("tfaw", assertIs<Result.Success<PreferredListing?>>(listing).value?.seller)
    }

    @Test
    fun testNoPreferredSellerHasIt() = runTest {
        // Given: a slabbed copy and a later printing don't count for a pull list
        val search = Search(
            answer = { EbaySearchResponse() },
            sellersAnswer = {
                EbaySearchResponse(listOf(item("Batman #150 CGC 9.8", "90.00", seller = "tfaw"), item("Batman #150 2nd Printing", "4.00", seller = "tfaw")))
            },
        )

        // When / Then
        assertEquals(Result.Success(null), EbayMarketplace(search, now = { now }).findPreferredListing(SellerLookup("Batman", "150", listOf("tfaw"))))
    }

    @Test
    fun testNoPreferredSellersNoCall() = runTest {
        // Given
        val search = Search(answer = { EbaySearchResponse() })

        // When
        val listing = EbayMarketplace(search, now = { now }).findPreferredListing(SellerLookup("Batman", "150"))

        // Then
        assertEquals(Result.Success(null), listing)
        assertTrue(search.sellerCalls.isEmpty())
    }

    @Test
    fun testLookupSearchesWithoutCatalogPunctuation() = runTest {
        // Given: Metron's series name
        val search = Search(answer = { EbaySearchResponse() })

        // When
        EbayMarketplace(search, now = { now }).findPreferredListing(SellerLookup("Batman & Robin: Year One – Dynamic Duos", "5", listOf("tfaw")))

        // Then: the keywords sellers' titles actually contain
        assertEquals(listOf("Batman Robin Year One Dynamic Duos 5"), search.sellerKeywords)
    }

    @Test
    fun testASellerWithOnlyOtherCoversIsSkipped() = runTest {
        // Given: the top seller has only Cover B and a ratio variant; the next has Cover A, written "#5A"
        val coverA = item("Batman and Robin Year One Dynamic Duos #5A Stock Image", "4.99", seller = "mycomicshop")
        val search = Search(
            answer = { EbaySearchResponse() },
            sellersAnswer = {
                EbaySearchResponse(
                    listOf(
                        item("Batman & Robin Year One Dynamic Duos #5 CVR B Fiumara VAR", "5.98", seller = "imperium-collectibles"),
                        item("Batman & Robin Year One Dynamic Duos #5 1:25 Ratio Variant", "24.99", seller = "imperium-collectibles"),
                        coverA,
                    ),
                )
            },
        )

        // When
        val listing = EbayMarketplace(search, now = { now })
            .findPreferredListing(SellerLookup("Batman & Robin: Year One – Dynamic Duos", "5", listOf("imperium-collectibles", "mycomicshop")))

        // Then: a pull list wants Cover A, so the first seller with one wins
        assertEquals(Result.Success(PreferredListing("mycomicshop", coverA.itemWebUrl!!)), listing)
    }

    @Test
    fun testSellsComicsSearchesTheWholeCategory() = runTest {
        // Given
        val search = Search(answer = { EbaySearchResponse() }, sellersAnswer = { EbaySearchResponse(listOf(item("Saga #1", "3.00", seller = "tfaw"))) })

        // When
        val sells = EbayMarketplace(search, now = { now }).sellsComics("tfaw")

        // Then: no keywords, just the seller
        assertEquals(Result.Success(true), sells)
        assertEquals(listOf(""), search.sellerKeywords)
        assertEquals(listOf(listOf("tfaw")), search.sellerCalls.map { it.first.toList() })
    }

    @Test
    fun testASellerWithNoComicsForSale() = runTest {
        // Given
        val search = Search(answer = { EbaySearchResponse() })

        // When / Then
        assertEquals(Result.Success(false), EbayMarketplace(search, now = { now }).sellsComics("not-a-real-seller"))
    }

    @Test
    fun testSellerLookupIsCachedForAnHour() = runTest {
        // Given
        val search = Search(answer = { EbaySearchResponse() }, sellersAnswer = { EbaySearchResponse(listOf(item("Batman #150", "4.99", seller = "tfaw"))) })
        val marketplace = EbayMarketplace(search, now = { now })
        val lookup = SellerLookup("Batman", "150", listOf("tfaw"))

        // When
        marketplace.findPreferredListing(lookup)
        now = now.plusSeconds(30 * 60)
        marketplace.findPreferredListing(lookup)
        now = now.plusSeconds(31 * 60)
        marketplace.findPreferredListing(lookup)

        // Then
        assertEquals(2, search.sellerCalls.size)
    }

    @Test
    fun testPriceCheckIgnoresPreferredSellers() = runTest {
        // Given
        val search = Search(answer = { EbaySearchResponse(listOf(item("Batman #150", "5.00", seller = "stranger"))) })

        // When
        EbayMarketplace(search, now = { now }).check(PriceCheck("Batman", "150"))

        // Then: Price Check always looks at every seller
        assertTrue(search.sellerCalls.isEmpty())
    }

    @Test
    fun testRepeatChecksWithinAnHourDontCallEbay() = runTest {
        // Given
        val search = Search { EbaySearchResponse(listOf(item("Batman #150", "5.00"))) }
        val marketplace = EbayMarketplace(search, now = { now })
        val check = PriceCheck("Batman", "150")

        // When
        marketplace.check(check)
        now = now.plusSeconds(30 * 60)
        marketplace.check(check)
        now = now.plusSeconds(31 * 60)
        val refreshed = marketplace.check(check)

        // Then: cached in memory for an hour, well inside eBay's six-hour rule, then fetched again
        assertEquals(2, search.calls.size)
        assertEquals(now.toEpochMilli(), refreshed.fetchedAtEpochMillis)
    }

    @Test
    fun testAListingWithoutTheEssentialsIsLeftOut() = runTest {
        // Given
        val good = item("Batman #150", "5.00")
        val search = Search {
            EbaySearchResponse(
                listOf(
                    good.copy(
                        buyingOptions = listOf("AUCTION", "BEST_OFFER", "CLASSIFIED_AD"),
                        image = EbayImage("http://i.ebayimg.com/plain-http.jpg"),
                        shippingOptions = listOf(
                            EbayShippingOption(null),
                            EbayShippingOption(EbayAmount("9.00", "USD")),
                            EbayShippingOption(EbayAmount("4.00", "USD")),
                        ),
                    ),
                    good.copy(title = null),
                    good.copy(title = " "),
                    good.copy(price = null),
                    good.copy(price = EbayAmount("free", "USD")),
                    good.copy(price = EbayAmount("-1", "USD")),
                    good.copy(itemWebUrl = null),
                    good.copy(itemWebUrl = "javascript:alert(1)"),
                ),
            )
        }

        // When
        val listing = EbayMarketplace(search, now = { now }).check(PriceCheck("Batman", "150")).listings.single()

        // Then: only what the app can use, with the cheapest shipping
        assertEquals(setOf(BuyingOption.AUCTION, BuyingOption.BEST_OFFER), listing.buyingOptions)
        assertNull(listing.imageUrl)
        assertEquals(Money(400, "USD"), listing.shipping)
    }

    @Test
    fun testEbaysFailureIsPassedOnAndNotRemembered() = runTest {
        // Given
        val down = Result.Failure(EbayErrors.unreachable())
        val search = Search { EbaySearchResponse(listOf(item("Batman #150", "5.00")), gradeAspect("9.4 Near Mint")) }
        val marketplace = EbayMarketplace(search, now = { now })
        val graded = PriceCheck("Batman", "150", grade = ComicBookGrade.NEAR_MINT)

        // When / Then: any search failing fails the check
        search.failWhen = { true }
        assertEquals(down, marketplace.findListings(graded))
        assertEquals(down, marketplace.findPreferredListing(SellerLookup("Batman", "150", listOf("mycomicshop"))))
        assertEquals(down, marketplace.sellsComics("mycomicshop"))
        search.failWhen = { aspectFilter -> aspectFilter.isNotEmpty() }
        assertEquals(down, marketplace.findListings(graded), "The search narrowed to the grade")

        // When / Then: eBay is back
        search.failWhen = { false }
        assertIs<Result.Success<*>>(marketplace.findListings(graded))
    }
}
