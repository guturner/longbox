package com.guturner.longbox.server.marketplace.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.marketplace.dtos.MarketplaceListingsResponse
import com.guturner.longbox.contract.marketplace.dtos.PreferredListingDto
import com.guturner.longbox.contract.marketplace.dtos.PreferredSellersDto
import com.guturner.longbox.server.FakeEbay
import com.guturner.longbox.server.ServerUnderTest
import com.guturner.longbox.server.common.EbayConfig
import com.guturner.longbox.server.longboxServer
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarketplaceRoutesTest {

    /** With eBay's keys, or without them ([configured] false), as when EBAY_CLIENT_ID and EBAY_CLIENT_SECRET aren't set. */
    private fun longbox(
        configured: Boolean = true,
        test: suspend ServerUnderTest.() -> Unit,
    ) = longboxServer({ it.copy(ebay = if (configured) EbayConfig("ebay-client", "ebay-secret", "EBAY_US", requestsPerDay = 5_000) else null) }, test = test)

    /** What eBay was asked to search for. */
    private fun ServerUnderTest.searches() = ebay.requests.filter { it.url.encodedPath.endsWith("/item_summary/search") }.map { it.url.parameters }

    private suspend fun HttpClient.putSellers(vararg names: String) = put("$API_V1/marketplace/preferred-sellers") {
        contentType(ContentType.Application.Json)
        setBody(PreferredSellersDto(names.toList()))
    }

    @Test
    fun testListingsRequireSignIn() = longbox {
        // When
        val response = jsonClient().get("$API_V1/marketplace/listings?series=Batman&issue=150")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue(ebay.requests.isEmpty())
    }

    @Test
    fun testAPriceCheckFindsTheCopiesItDescribes() = longbox {
        // Given: preferred sellers are for Find on eBay, not Price Check
        ebay.listings += FakeEbay.Listing("Batman #150 Cover B 2nd Printing CGC 9.4", "60.00", shipping = "5.00", seller = "slabs4u")
        ebay.listings += FakeEbay.Listing("Batman #150 Cover B 2nd Printing", "4.00", seller = "mycomicshop") // raw
        ebay.listings += FakeEbay.Listing("Batman #150 Cover B CGC 9.4", "40.00", seller = "mycomicshop") // a first printing
        ebay.listings += FakeEbay.Listing("Batman #150 2nd Printing CGC 9.4", "40.00", seller = "mycomicshop") // Cover A
        ebay.listings += FakeEbay.Listing("Batman #150 Cover B 2nd Printing CGC 8.0", "30.00", seller = "mycomicshop") // too worn
        val client = signedIn()
        client.putSellers("mycomicshop")

        // When
        val response = client.get("$API_V1/marketplace/listings?series=Batman&issue=150&printing=2&cover=Cover%20B&grade=NEAR_MINT&slab=SLABBED")

        // Then
        val listing = response.body<MarketplaceListingsResponse>().listings.single()
        assertEquals("Batman #150 Cover B 2nd Printing CGC 9.4", listing.title)
        assertEquals(listOf("BUY_IT_NOW"), listing.buyingOptions)
        assertEquals("Batman 150" to null, searches().last().let { it["q"] to it["filter"] })
    }

    @Test
    fun testMissingIssueOrUnknownGradeIsABadRequest() = longbox {
        // Given
        val client = signedIn()

        // When / Then
        assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/marketplace/listings?series=Batman").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/marketplace/listings?series=Batman&issue=150&grade=GEM").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/marketplace/listings?series=Batman&issue=150&printing=0").status)
        assertTrue(ebay.requests.isEmpty())
    }

    @Test
    fun testWithoutEbayKeysTheAppIsToldPriceCheckIsOff() = longbox(configured = false) {
        // Given: the server started without EBAY_CLIENT_ID / EBAY_CLIENT_SECRET

        // When
        val response = signedIn().get("$API_V1/marketplace/listings?series=Batman&issue=150")

        // Then: a message the app can show, and not a 401 that would sign the user out
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue("EBAY_CLIENT_ID" in response.body<ApplicationErrorDto>().message)
    }

    @Test
    fun testPreferredSellersAreSavedTidiedAndReadBack() = longbox(configured = false) {
        // Given: no eBay keys, which doesn't stop editing the list
        val client = signedIn()

        // When
        val saved = client.putSellers(" @mycomicshop ", "MyComicShop", "tfaw").body<PreferredSellersDto>()

        // Then: trimmed, "@" dropped, the repeat (any case) removed, order kept
        assertEquals(PreferredSellersDto(listOf("mycomicshop", "tfaw")), saved)
        assertEquals(saved, client.get("$API_V1/marketplace/preferred-sellers").body<PreferredSellersDto>())
    }

    @Test
    fun testInvalidOrTooManySellersAreRefused() = longbox {
        // Given
        val client = signedIn()

        // When
        val invalid = client.putSellers("good-seller", "bad|seller")
        val tooMany = client.putSellers(*Array(11) { "seller$it" })

        // Then: nothing saved, and the app gets a message it can show
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        assertTrue("bad|seller" in invalid.body<ApplicationErrorDto>().message)
        assertEquals(HttpStatusCode.BadRequest, tooMany.status)
        assertEquals(PreferredSellersDto(emptyList()), client.get("$API_V1/marketplace/preferred-sellers").body<PreferredSellersDto>())
    }

    @Test
    fun testPreferredSellerLookupUsesTheAccountsListInOrder() = longbox {
        // Given: the account's first choice only has another issue, its second has two copies, and a stranger is cheapest
        ebay.listings += FakeEbay.Listing("Batman #149", "1.00", seller = "tfaw")
        ebay.listings += FakeEbay.Listing("Batman #150 near mint", "9.00", seller = "mycomicshop")
        ebay.listings += FakeEbay.Listing("Batman #150", "4.00", seller = "mycomicshop")
        ebay.listings += FakeEbay.Listing("Batman #150 bargain", "0.50", seller = "stranger")
        val client = signedIn()
        client.putSellers("tfaw", "mycomicshop")

        // When
        val answer = client.get("$API_V1/marketplace/preferred-listing?series=Batman&issue=150").body<PreferredListingDto>()
        ebay.listings += FakeEbay.Listing("Batman #151 first", "8.00", seller = "tfaw")
        ebay.listings += FakeEbay.Listing("Batman #151 second", "2.00", seller = "mycomicshop")
        val next = client.get("$API_V1/marketplace/preferred-listing?series=Batman&issue=151").body<PreferredListingDto>()

        // Then: the first seller on the list who has it, dearer or not
        assertEquals("mycomicshop", answer.seller)
        assertTrue(answer.listingUrl.orEmpty().startsWith("https://www.ebay.com/itm/"))
        assertEquals("tfaw", next.seller)
    }

    @Test
    fun testNoPreferredSellersMeansNoLookup() = longbox {
        // When
        val answer = signedIn().get("$API_V1/marketplace/preferred-listing?series=Batman&issue=150").body<PreferredListingDto>()

        // Then: none, without asking eBay
        assertEquals(PreferredListingDto(), answer)
        assertTrue(ebay.requests.isEmpty())
    }

    @Test
    fun testWithoutEbayKeysTheLookupAnswersNone() = longbox(configured = false) {
        // Given
        val client = signedIn()
        client.putSellers("tfaw")

        // When
        val response = client.get("$API_V1/marketplace/preferred-listing?series=Batman&issue=150")

        // Then: Find on eBay still works, searching every seller
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(PreferredListingDto(), response.body<PreferredListingDto>())
    }

    @Test
    fun testPreferredSellersRequireSignIn() = longbox {
        // When / Then
        assertEquals(HttpStatusCode.Unauthorized, jsonClient().get("$API_V1/marketplace/preferred-sellers").status)
    }

    @Test
    fun testASearchTheServerCantMakeSenseOfNeverReachesEbay() = longbox {
        // Given
        val client = signedIn()
        ebay.listings += FakeEbay.Listing("Batman #150", "4.99", seller = "mycomicshop")
        client.putSellers("mycomicshop")
        val asked = ebay.requests.size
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
        assertEquals(asked, ebay.requests.size)
    }

    @Test
    fun testACheckWithJustTheTitleAndIssueIsForRawCopies() = longbox {
        // Given
        ebay.listings += FakeEbay.Listing("Batman #150 CGC 9.8", "99.00")
        ebay.listings += FakeEbay.Listing("Batman #150", "4.99")

        // When
        val response = signedIn().get("$API_V1/marketplace/listings?series=Batman&issue=150&cover=")

        // Then
        assertEquals(listOf("Batman #150"), response.body<MarketplaceListingsResponse>().listings.map { it.title })
    }
}
