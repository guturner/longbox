package com.guturner.longbox.data.marketplace.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.marketplace.entities.BuyingOption
import com.guturner.longbox.domain.marketplace.entities.ComicBookGrade
import com.guturner.longbox.domain.marketplace.entities.MarketplaceListings
import com.guturner.longbox.domain.marketplace.entities.Money
import com.guturner.longbox.domain.marketplace.entities.PreferredListing
import com.guturner.longbox.domain.marketplace.entities.PriceCheck
import com.guturner.longbox.domain.marketplace.entities.SellerLookup
import com.guturner.longbox.domain.marketplace.entities.SlabPreference
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LongboxApiMarketplaceRepositoryTest {

    private val requests = mutableListOf<HttpRequestData>()
    private var status = HttpStatusCode.OK
    private var body = """{"listings":[{"title":"Batman #150 CGC 9.4","price":{"minorUnits":6000,"currency":"USD"},""" +
        """"shipping":{"minorUnits":500,"currency":"USD"},"buyingOptions":["BUY_IT_NOW","SOMETHING_NEW"],""" +
        """"numericGrade":9.4,"listingUrl":"https://www.ebay.com/itm/1"}],"gradeMatched":true,"fetchedAtEpochMillis":42}"""

    private val repository = LongboxApiMarketplaceRepository(
        LongboxApiClient(
            MockEngine { request ->
                requests += request
                respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
            },
            "http://longbox.test",
            SessionTransport.CookieSession,
        ),
    )

    @Test
    fun testPriceCheckGoesToTheServerAsQueryParameters() = runTest {
        // Given / When
        val result = repository.findListings(PriceCheck("Batman", "150", 2, "Cover B", ComicBookGrade.NEAR_MINT, SlabPreference.SLABBED))

        // Then
        val request = requests.single()
        assertEquals("$API_V1/marketplace/listings", request.url.encodedPath)
        assertEquals("Batman", request.url.parameters["series"])
        assertEquals("150", request.url.parameters["issue"])
        assertEquals("2", request.url.parameters["printing"])
        assertEquals("Cover B", request.url.parameters["cover"])
        assertEquals("NEAR_MINT", request.url.parameters["grade"])
        assertEquals("SLABBED", request.url.parameters["slab"])
        val listing = assertIs<Result.Success<MarketplaceListings>>(result).value.listings.single()
        assertEquals(Money(6_000, "USD"), listing.price)
        assertEquals(setOf(BuyingOption.BUY_IT_NOW), listing.buyingOptions, "A buying option the app doesn't know is skipped")
    }

    @Test
    fun testPreferredListingLookupSendsOnlyTheIssue() = runTest {
        // Given: the server keeps the sellers and answers with the first who has it
        body = """{"seller":"tfaw","listingUrl":"https://www.ebay.com/itm/42"}"""

        // When
        val result = repository.findPreferredListing(SellerLookup("Batman", "150", sellers = listOf("ignored")))

        // Then
        val request = requests.single()
        assertEquals("$API_V1/marketplace/preferred-listing", request.url.encodedPath)
        assertEquals("Batman", request.url.parameters["series"])
        assertEquals("150", request.url.parameters["issue"])
        assertEquals(null, request.url.parameters["seller"])
        assertEquals(Result.Success(PreferredListing("tfaw", "https://www.ebay.com/itm/42")), result)
    }

    @Test
    fun testNoPreferredSellerWithIt() = runTest {
        // Given
        body = """{}"""

        // When / Then
        assertEquals(Result.Success(null), repository.findPreferredListing(SellerLookup("Batman", "150")))
    }

    @Test
    fun testOnlyHttpsListingsAreOpened() = runTest {
        // Given
        body = """{"seller":"tfaw","listingUrl":"javascript:alert(1)"}"""

        // When / Then
        assertEquals(Result.Success(null), repository.findPreferredListing(SellerLookup("Batman", "150")))
    }

    @Test
    fun testServersMessageReachesTheApp() = runTest {
        // Given: the server has no eBay keys
        status = HttpStatusCode.BadRequest
        body = """{"code":"bad_request","message":"Price Check isn't set up on the server yet."}"""

        // When
        val result = repository.findListings(PriceCheck("Batman", "150"))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Price Check isn't set up on the server yet.")), result)
    }
}
