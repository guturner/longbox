package com.guturner.longbox.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A stand-in for eBay's APIs, for tests that run the whole server: an app token for the client credentials, a
 * search answering with [listings], and an empty rate-limits report. Keeps every request it was sent.
 */
class FakeEbay {
    /** A listing for sale: title, price and shipping in US dollars, and the seller. */
    data class Listing(
        val title: String,
        val price: String,
        val shipping: String = "4.99",
        val seller: String = "comicshop",
    )

    val listings = CopyOnWriteArrayList<Listing>()
    val requests = CopyOnWriteArrayList<HttpRequestData>()

    fun httpClient(): HttpClient = HttpClient(
        MockEngine { request ->
            requests += request
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when {
                request.url.encodedPath.endsWith("/oauth2/token") -> respond("""{"access_token":"ebay-app-token","expires_in":7200}""", HttpStatusCode.OK, json)
                request.url.encodedPath.endsWith("/item_summary/search") -> respond(search(), HttpStatusCode.OK, json)
                request.url.encodedPath.endsWith("/rate_limit/") -> respond("""{"rateLimits":[]}""", HttpStatusCode.OK, json)
                else -> respond("", HttpStatusCode.NotFound)
            }
        },
    ) {
        expectSuccess = false
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }

    private fun search() = listings.joinToString(",", """{"itemSummaries":[""", "]}") { listing ->
        """
        {"title":"${listing.title}","price":{"value":"${listing.price}","currency":"USD"},
         "shippingOptions":[{"shippingCost":{"value":"${listing.shipping}","currency":"USD"}}],
         "buyingOptions":["FIXED_PRICE"],"condition":"Very Good","seller":{"username":"${listing.seller}"},
         "itemWebUrl":"https://www.ebay.com/itm/${listing.title.hashCode().toLong() and 0xFFFFFF}"}
        """.trimIndent()
    }
}
