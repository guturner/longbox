package com.guturner.longbox.server.collecting.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.server.FakeCoverHost
import com.guturner.longbox.server.ServerUnderTest
import com.guturner.longbox.server.longboxServer
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImageProxyRoutesTest {

    private fun MockRequestHandleScope.image(
        bytes: ByteArray,
        type: String = "image/jpeg",
        extraHeaders: Map<String, String> = emptyMap(),
    ) = respond(
        content = bytes,
        status = HttpStatusCode.OK,
        headers = headersOf(*(mapOf(HttpHeaders.ContentType to type) + extraHeaders).map { (k, v) -> k to listOf(v) }.toTypedArray()),
    )

    private suspend fun ServerUnderTest.fetch(src: String?) = signedIn().get("$API_V1/image") { if (src != null) parameter("src", src) }

    @Test
    fun testProxyRequiresSignIn() = longboxServer {
        // When
        val response = jsonClient().get("$API_V1/image") { parameter("src", COVER_URL) }

        // Then: not an open proxy
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue(covers.requests.isEmpty())
    }

    @Test
    fun testProxiesImageFromAllowedHost() = longboxServer {
        // When
        val response = fetch(COVER_URL)

        // Then: the same bytes and type, cached by the browser for a week
        assertEquals(HttpStatusCode.OK, response.status)
        assertContentEquals(FakeCoverHost.JPEG_BYTES, response.readRawBytes())
        assertEquals(ContentType.Image.JPEG, response.headers[HttpHeaders.ContentType]?.let(ContentType::parse))
        assertEquals("private, max-age=604800, immutable", response.headers[HttpHeaders.CacheControl])
        assertEquals(COVER_URL, covers.requests.single().url.toString())
    }

    @Test
    fun testRefusesHostsNotOnTheAllowList() = longboxServer {
        // When / Then: no server-side request forgery to arbitrary or internal hosts
        for (src in listOf(
            "https://evil.example/cover.jpg",
            "https://static.metron.cloud.evil.example/cover.jpg",
            "https://169.254.169.254/latest/meta-data/",
            "https://localhost/admin",
        )) {
            assertEquals(HttpStatusCode.BadRequest, fetch(src).status, src)
        }
        assertTrue(covers.requests.isEmpty())
    }

    @Test
    fun testRefusesPlainHttpAndOtherPorts() = longboxServer {
        // When / Then
        assertEquals(HttpStatusCode.BadRequest, fetch("http://static.metron.cloud/media/issue/a.jpg").status)
        assertEquals(HttpStatusCode.BadRequest, fetch("https://static.metron.cloud:8443/media/issue/a.jpg").status)
        assertTrue(covers.requests.isEmpty())
    }

    @Test
    fun testRefusesMissingOrUnreadableSource() = longboxServer {
        // When / Then
        assertEquals(HttpStatusCode.BadRequest, fetch(null).status)
        assertEquals(HttpStatusCode.BadRequest, fetch("not a url").status)
        assertTrue(covers.requests.isEmpty())
    }

    @Test
    fun testRefusesNonImageResponses() = longboxServer {
        // Given: the CDN (or something pretending to be it) returns a web page
        covers.answer = { image("<script>alert(1)</script>".encodeToByteArray(), type = "text/html") }

        // When
        val response = fetch(COVER_URL)

        // Then: never relayed from our origin, where it could run as script
        assertEquals(HttpStatusCode.BadGateway, response.status)
    }

    @Test
    fun testUpstreamErrorIsBadGateway() = longboxServer {
        // Given
        covers.answer = { respond("", HttpStatusCode.NotFound) }

        // When / Then
        assertEquals(HttpStatusCode.BadGateway, fetch(COVER_URL).status)
    }

    @Test
    fun testRefusesImagesOverEightMegabytes() = longboxServer {
        // Given: the CDN announces a huge file
        covers.answer = { image(FakeCoverHost.JPEG_BYTES, extraHeaders = mapOf(HttpHeaders.ContentLength to "${8L * 1024 * 1024 + 1}")) }

        // When / Then
        assertEquals(HttpStatusCode.BadGateway, fetch(COVER_URL).status)
    }

    @Test
    fun testRefusesOversizedImagesSentWithoutALength() = longboxServer {
        // Given: the CDN streams more than 8 MB and never says how much
        covers.answer = { image(FakeCoverHost.JPEG_BYTES + ByteArray(8 * 1024 * 1024)) }

        // When / Then: refused, not cut off at 8 MB and sent as a broken image
        assertEquals(HttpStatusCode.BadGateway, fetch(COVER_URL).status)
    }

    private companion object {
        const val COVER_URL = "https://static.metron.cloud/media/issue/2024/10/absolute-batman-1.jpg"
    }
}
