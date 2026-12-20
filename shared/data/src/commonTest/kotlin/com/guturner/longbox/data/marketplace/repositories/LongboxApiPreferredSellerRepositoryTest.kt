package com.guturner.longbox.data.marketplace.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LongboxApiPreferredSellerRepositoryTest {

    private val requests = mutableListOf<HttpRequestData>()
    private val bodies = mutableListOf<String>()
    private var status = HttpStatusCode.OK
    private var body = """{"sellers":["tfaw","mycomicshop"]}"""

    private val repository = LongboxApiPreferredSellerRepository(
        LongboxApiClient(
            MockEngine { request ->
                requests += request
                bodies += request.body.toByteArray().decodeToString()
                respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
            },
            "http://longbox.test",
            SessionTransport.CookieSession,
        ),
    )

    @Test
    fun testLoadsTheAccountsList() = runTest {
        // Given / When
        val result = repository.preferredSellers()

        // Then
        assertEquals(Result.Success(listOf("tfaw", "mycomicshop")), result)
        assertEquals("$API_V1/marketplace/preferred-sellers", requests.single().url.encodedPath)
    }

    @Test
    fun testSavePutsTheWholeListInOrder() = runTest {
        // Given / When
        val result = repository.save(listOf("tfaw", "mycomicshop"))

        // Then
        assertEquals(HttpMethod.Put, requests.single().method)
        assertEquals("""{"sellers":["tfaw","mycomicshop"]}""", bodies.single())
        assertEquals(Result.Success(listOf("tfaw", "mycomicshop")), result)
    }

    @Test
    fun testServersRefusalReachesTheApp() = runTest {
        // Given
        status = HttpStatusCode.BadRequest
        body = """{"code":"bad_request","message":"Up to 10 preferred sellers."}"""

        // When / Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Up to 10 preferred sellers.")), repository.save(listOf("a")))
    }
}
