package com.guturner.longbox.data.monitoring.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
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

class LongboxApiUsageRepositoryTest {

    private val requests = mutableListOf<HttpRequestData>()
    private var body = """{"range":"week","bucketStarts":[0],"generatedAt":5,"providers":[{"provider":"metron","resources":["issue"]}]}"""
    private var status = HttpStatusCode.OK

    private val repository = LongboxApiUsageRepository(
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
    fun testAsksForTheRangeAndReadsTheReport() = runTest {
        // When
        val result = repository.findUsage(ApiUsageRange.WEEK)

        // Then
        val report = assertIs<Result.Success<*>>(result).value as com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
        assertEquals(ApiUsageRange.WEEK, report.range)
        assertEquals(listOf(IntegrationId.METRON), report.providers.map { it.provider })
        assertEquals(5, report.generatedAtEpochMillis)
        assertEquals("$API_V1/api-usage", requests.single().url.encodedPath)
        assertEquals("week", requests.single().url.parameters["range"])
    }

    @Test
    fun testARangeThisAppDoesntKnowIsAFailure() = runTest {
        // Given
        body = """{"range":"year"}"""

        // When / Then
        assertIs<Result.Failure>(repository.findUsage(ApiUsageRange.DAY))
    }

    @Test
    fun testAServerErrorIsAFailure() = runTest {
        // Given
        status = HttpStatusCode.InternalServerError
        body = """{"code":"internal","message":"Something went wrong"}"""

        // When / Then
        assertIs<Result.Failure>(repository.findUsage(ApiUsageRange.DAY))
    }
}
