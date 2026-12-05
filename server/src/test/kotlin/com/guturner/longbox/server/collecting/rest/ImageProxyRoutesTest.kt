package com.guturner.longbox.server.collecting.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImageProxyRoutesTest {

    private val sessions = TestSessions()

    /** Every request the proxy made to the image CDN. */
    private val upstreamRequests = mutableListOf<HttpRequestData>()

    /** What the CDN answers; a small JPEG by default. */
    private var cdn: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { image(JPEG_BYTES) }
    private val cdnClient = HttpClient(
        MockEngine { request ->
            upstreamRequests += request
            cdn(this, request)
        },
    )

    private fun ApplicationTestBuilder.api() =
        longboxApi(sessions.tokens) { imageProxyRoutes(cdnClient, allowedHosts = setOf("static.metron.cloud", "metron.cloud")) }

    private fun MockRequestHandleScope.image(
        bytes: ByteArray,
        type: String = "image/jpeg",
        extraHeaders: Map<String, String> = emptyMap(),
    ) = respond(
        content = bytes,
        status = HttpStatusCode.OK,
        headers = headersOf(*(mapOf(HttpHeaders.ContentType to type) + extraHeaders).map { (k, v) -> k to listOf(v) }.toTypedArray()),
    )

    private suspend fun ApplicationTestBuilder.fetch(src: String?) =
        jsonClient(sessions.signIn().tokens.accessToken).get("$API_V1/image") { if (src != null) parameter("src", src) }

    @Test
    fun testProxyRequiresSignIn() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().get("$API_V1/image") { parameter("src", COVER_URL) }

        // Then: not an open proxy
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue(upstreamRequests.isEmpty())
    }

    @Test
    fun testProxiesImageFromAllowedHost() = testApplication {
        // Given
        api()

        // When
        val response = fetch(COVER_URL)

        // Then: the same bytes and type, cached by the browser for a week
        assertEquals(HttpStatusCode.OK, response.status)
        assertContentEquals(JPEG_BYTES, response.readRawBytes())
        assertEquals(ContentType.Image.JPEG, response.headers[HttpHeaders.ContentType]?.let(ContentType::parse))
        assertEquals("private, max-age=604800, immutable", response.headers[HttpHeaders.CacheControl])
        assertEquals(COVER_URL, upstreamRequests.single().url.toString())
    }

    @Test
    fun testRefusesHostsNotOnTheAllowList() = testApplication {
        // Given
        api()

        // When / Then: no server-side request forgery to arbitrary or internal hosts
        for (src in listOf(
            "https://evil.example/cover.jpg",
            "https://static.metron.cloud.evil.example/cover.jpg",
            "https://169.254.169.254/latest/meta-data/",
            "https://localhost/admin",
        )) {
            assertEquals(HttpStatusCode.BadRequest, fetch(src).status, src)
        }
        assertTrue(upstreamRequests.isEmpty())
    }

    @Test
    fun testRefusesPlainHttpAndOtherPorts() = testApplication {
        // Given
        api()

        // When / Then
        assertEquals(HttpStatusCode.BadRequest, fetch("http://static.metron.cloud/media/issue/a.jpg").status)
        assertEquals(HttpStatusCode.BadRequest, fetch("https://static.metron.cloud:8443/media/issue/a.jpg").status)
        assertTrue(upstreamRequests.isEmpty())
    }

    @Test
    fun testRefusesMissingOrUnreadableSource() = testApplication {
        // Given
        api()

        // When / Then
        assertEquals(HttpStatusCode.BadRequest, fetch(null).status)
        assertEquals(HttpStatusCode.BadRequest, fetch("not a url").status)
        assertTrue(upstreamRequests.isEmpty())
    }

    @Test
    fun testRefusesNonImageResponses() = testApplication {
        // Given: the CDN (or something pretending to be it) returns a web page
        api()
        cdn = { image("<script>alert(1)</script>".encodeToByteArray(), type = "text/html") }

        // When
        val response = fetch(COVER_URL)

        // Then: never relayed from our origin, where it could run as script
        assertEquals(HttpStatusCode.BadGateway, response.status)
    }

    @Test
    fun testUpstreamErrorIsBadGateway() = testApplication {
        // Given
        api()
        cdn = { respond("", HttpStatusCode.NotFound) }

        // When / Then
        assertEquals(HttpStatusCode.BadGateway, fetch(COVER_URL).status)
    }

    @Test
    fun testRefusesImagesOverEightMegabytes() = testApplication {
        // Given: the CDN announces a huge file
        api()
        cdn = { image(JPEG_BYTES, extraHeaders = mapOf(HttpHeaders.ContentLength to "${8L * 1024 * 1024 + 1}")) }

        // When / Then
        assertEquals(HttpStatusCode.BadGateway, fetch(COVER_URL).status)
    }

    @Test
    fun testRefusesOversizedImagesSentWithoutALength() = testApplication {
        // Given: the CDN streams more than 8 MB and never says how much
        api()
        cdn = { image(JPEG_BYTES + ByteArray(8 * 1024 * 1024)) }

        // When / Then: refused, not cut off at 8 MB and sent as a broken image
        assertEquals(HttpStatusCode.BadGateway, fetch(COVER_URL).status)
    }

    private companion object {
        const val COVER_URL = "https://static.metron.cloud/media/issue/2024/10/absolute-batman-1.jpg"
        val JPEG_BYTES = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
    }
}
