package com.guturner.longbox.server.marketplace.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.marketplace.dtos.MarketplaceListingsResponse
import com.guturner.longbox.contract.marketplace.dtos.PreferredListingDto
import com.guturner.longbox.contract.marketplace.dtos.PreferredSellersDto
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.BuyingOption
import com.guturner.longbox.domain.marketplace.entities.ComicBookGrade
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListing
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.Money
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.entities.SlabPreference
import com.guturner.longbox.domain.marketplace.repositories.ComicBookMarketplaceRepository
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import com.guturner.longbox.server.marketplace.ports.PreferredSellerStore
import com.guturner.longbox.server.marketplace.services.MarketplaceService
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarketplaceRoutesTest {

    private val sessions = TestSessions()

    private val marketplace = object : ComicBookMarketplaceRepository {
        val checks = mutableListOf<PriceCheck>()
        val lookups = mutableListOf<SellerLookup>()
        override suspend fun findPreferredListing(lookup: SellerLookup): Result<PreferredListing?> {
            lookups += lookup
            return Result.Success(PreferredListing(lookup.sellers.last(), "https://www.ebay.com/itm/7"))
        }

        override suspend fun findListings(priceCheck: PriceCheck): Result<MarketplaceListings> {
            checks += priceCheck
            val listing = MarketplaceListing(
                title = "Batman #150 CGC 9.4",
                price = Money(6_000, "USD"),
                shipping = Money(500, "USD"),
                buyingOptions = setOf(BuyingOption.BUY_IT_NOW),
                condition = null,
                numericGrade = 9.4,
                imageUrl = "https://i.ebayimg.com/images/g/abc/s-l300.jpg",
                listingUrl = "https://www.ebay.com/itm/1",
            )
            return Result.Success(MarketplaceListings(listOf(listing), gradeMatched = true, fetchedAtEpochMillis = 42))
        }
    }

    private val sellers = object : PreferredSellerStore {
        val byUser = mutableMapOf<UUID, List<String>>()
        override suspend fun list(userId: UUID): List<String> = byUser[userId].orEmpty()
        override suspend fun replace(
            userId: UUID,
            sellers: List<String>,
        ): List<String> {
            byUser[userId] = sellers
            return sellers
        }
    }

    private fun ApplicationTestBuilder.api(configured: Boolean = true) = longboxApi(sessions.tokens) {
        marketplaceRoutes(MarketplaceService(if (configured) marketplace else null, sellerCheck = null, store = sellers))
    }

    private suspend fun ApplicationTestBuilder.signedIn(): HttpClient = jsonClient(sessions.signIn().tokens.accessToken)

    private suspend fun HttpClient.putSellers(vararg names: String) = put("$API_V1/marketplace/preferred-sellers") {
        contentType(ContentType.Application.Json)
        setBody(PreferredSellersDto(names.toList()))
    }

    @Test
    fun testListingsRequireSignIn() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().get("$API_V1/marketplace/listings?series=Batman&issue=150")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue(marketplace.checks.isEmpty())
    }

    @Test
    fun testPriceCheckIsPassedThrough() = testApplication {
        // Given: preferred sellers are for Find on eBay, not Price Check
        api()
        val client = signedIn()
        client.putSellers("mycomicshop", "tfaw")

        // When
        val response = client.get("$API_V1/marketplace/listings?series=Batman&issue=150&printing=2&cover=Cover%20B&grade=NEAR_MINT&slab=SLABBED")

        // Then
        assertEquals(
            PriceCheck("Batman", "150", 2, "Cover B", ComicBookGrade.NEAR_MINT, SlabPreference.SLABBED),
            marketplace.checks.single(),
        )
        val listing = response.body<MarketplaceListingsResponse>().listings.single()
        assertEquals("Batman #150 CGC 9.4", listing.title)
        assertEquals(listOf("BUY_IT_NOW"), listing.buyingOptions)
    }

    @Test
    fun testMissingIssueOrUnknownGradeIsABadRequest() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When / Then
        assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/marketplace/listings?series=Batman").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/marketplace/listings?series=Batman&issue=150&grade=GEM").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/marketplace/listings?series=Batman&issue=150&printing=0").status)
        assertTrue(marketplace.checks.isEmpty())
    }

    @Test
    fun testWithoutEbayKeysTheAppIsToldPriceCheckIsOff() = testApplication {
        // Given: the server started without EBAY_CLIENT_ID / EBAY_CLIENT_SECRET
        api(configured = false)

        // When
        val response = signedIn().get("$API_V1/marketplace/listings?series=Batman&issue=150")

        // Then: a message the app can show, and not a 401 that would sign the user out
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue("EBAY_CLIENT_ID" in response.body<ApplicationErrorDto>().message)
    }

    @Test
    fun testPreferredSellersAreSavedTidiedAndReadBack() = testApplication {
        // Given: no eBay keys, which doesn't stop editing the list
        api(configured = false)
        val client = signedIn()

        // When
        val saved = client.putSellers(" @mycomicshop ", "MyComicShop", "tfaw").body<PreferredSellersDto>()

        // Then: trimmed, "@" dropped, the repeat (any case) removed, order kept
        assertEquals(PreferredSellersDto(listOf("mycomicshop", "tfaw")), saved)
        assertEquals(saved, client.get("$API_V1/marketplace/preferred-sellers").body<PreferredSellersDto>())
    }

    @Test
    fun testInvalidOrTooManySellersAreRefused() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When
        val invalid = client.putSellers("good-seller", "bad|seller")
        val tooMany = client.putSellers(*Array(11) { "seller$it" })

        // Then: nothing saved, and the app gets a message it can show
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        assertTrue("bad|seller" in invalid.body<ApplicationErrorDto>().message)
        assertEquals(HttpStatusCode.BadRequest, tooMany.status)
        assertTrue(sellers.byUser.isEmpty())
    }

    @Test
    fun testPreferredSellerLookupUsesTheAccountsListInOrder() = testApplication {
        // Given
        api()
        val client = signedIn()
        client.putSellers("tfaw", "mycomicshop")

        // When
        val answer = client.get("$API_V1/marketplace/preferred-listing?series=Batman&issue=150").body<PreferredListingDto>()

        // Then
        assertEquals(listOf(SellerLookup("Batman", "150", listOf("tfaw", "mycomicshop"))), marketplace.lookups)
        assertEquals(PreferredListingDto("mycomicshop", "https://www.ebay.com/itm/7"), answer)
    }

    @Test
    fun testNoPreferredSellersMeansNoLookup() = testApplication {
        // Given
        api()

        // When
        val answer = signedIn().get("$API_V1/marketplace/preferred-listing?series=Batman&issue=150").body<PreferredListingDto>()

        // Then: none, without asking eBay
        assertEquals(PreferredListingDto(), answer)
        assertTrue(marketplace.lookups.isEmpty())
    }

    @Test
    fun testWithoutEbayKeysTheLookupAnswersNone() = testApplication {
        // Given
        api(configured = false)
        val client = signedIn()
        client.putSellers("tfaw")

        // When
        val response = client.get("$API_V1/marketplace/preferred-listing?series=Batman&issue=150")

        // Then: Find on eBay still works, searching every seller
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(PreferredListingDto(), response.body<PreferredListingDto>())
    }

    @Test
    fun testPreferredSellersRequireSignIn() = testApplication {
        // Given
        api()

        // When / Then
        assertEquals(HttpStatusCode.Unauthorized, jsonClient().get("$API_V1/marketplace/preferred-sellers").status)
    }

    @Test
    fun testASearchTheServerCantMakeSenseOfNeverReachesEbay() = testApplication {
        // Given
        api()
        val client = signedIn()
        client.putSellers("mycomicshop")
        val long = "x".repeat(500)
        val listings = "$API_V1/marketplace/listings"
        val lookup = "$API_V1/marketplace/preferred-listing"

        // When
        val responses = listOf(
            "$listings?issue=150", "$listings?series=%20&issue=150", "$listings?series=$long&issue=150", "$listings?series=Batman&issue=%20",
            "$listings?series=Batman&issue=$long", "$listings?series=Batman&issue=150&printing=first", "$listings?series=Batman&issue=150&cover=$long",
            "$listings?series=Batman&issue=150&slab=MAYBE",
            "$lookup?issue=150", "$lookup?series=%20&issue=150", "$lookup?series=$long&issue=150", "$lookup?series=Batman", "$lookup?series=Batman&issue=%20",
            "$lookup?series=Batman&issue=$long",
        ).map { client.get(it) }

        // Then
        responses.forEach { assertEquals(HttpStatusCode.BadRequest, it.status, it.call.request.url.toString().take(120)) }
        assertTrue(marketplace.checks.isEmpty())
        assertTrue(marketplace.lookups.isEmpty())
    }

    @Test
    fun testACheckWithJustTheTitleAndIssueIsForRawCopies() = testApplication {
        // Given
        api()

        // When
        signedIn().get("$API_V1/marketplace/listings?series=Batman&issue=150&cover=")

        // Then
        assertEquals(PriceCheck("Batman", "150", null, null, null, SlabPreference.RAW), marketplace.checks.single())
    }
}
