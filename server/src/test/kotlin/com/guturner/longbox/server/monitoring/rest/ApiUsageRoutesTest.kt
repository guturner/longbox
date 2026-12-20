package com.guturner.longbox.server.monitoring.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.monitoring.dtos.ApiUsageResponse
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.common.MonitoredProvider
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import com.guturner.longbox.server.monitoring.persistence.ApiUsageRow
import com.guturner.longbox.server.monitoring.persistence.ApiUsageStore
import com.guturner.longbox.server.monitoring.services.ApiUsageService
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class ApiUsageRoutesTest {

    private val sessions = TestSessions()

    private val store = object : ApiUsageStore {
        override suspend fun add(rows: List<ApiUsageRow>) = Unit

        override suspend fun since(minute: Long): List<ApiUsageRow> = emptyList()

        override suspend fun pruneBefore(minute: Long) = Unit
    }

    private val usage = ApiUsageService(store).apply {
        monitor(listOf(MonitoredProvider(IntegrationId.METRON, listOf(ApiLimit("burst", 20, 60, warnAt = 16, blockAt = 18)))))
        record(IntegrationId.METRON, "issue", ApiRequestOutcome.SUCCEEDED)
    }

    private fun ApplicationTestBuilder.api() = longboxApi(sessions.tokens) { apiUsageRoutes(usage) }

    private suspend fun ApplicationTestBuilder.signedIn(): HttpClient = jsonClient(sessions.signIn().tokens.accessToken)

    @Test
    fun testUsageNeedsSignIn() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().get("$API_V1/api-usage")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testUsageIsTheLastDayUnlessAsked() = testApplication {
        // Given
        api()

        // When
        val day = signedIn().get("$API_V1/api-usage").body<ApiUsageResponse>()
        val hour = signedIn().get("$API_V1/api-usage?range=hour").body<ApiUsageResponse>()

        // Then: the server's limits, with what it counted
        assertEquals("day", day.range)
        assertEquals(96, day.bucketStarts.size)
        assertEquals(60, hour.bucketStarts.size)
        val metron = hour.providers.single()
        assertEquals("metron", metron.provider)
        assertEquals(18, metron.limits.single().blockAt)
        assertEquals(1, metron.statuses.single().used)
        assertEquals("ESTIMATED", metron.statuses.single().source)
        assertEquals("SUCCEEDED", metron.requests.single().outcome)
    }

    @Test
    fun testAnUnknownRangeIsABadRequest() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().get("$API_V1/api-usage?range=year")

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testEverySignedInUserSeesTheSameServerWideUsage() = testApplication {
        // Given: the keys are the server's, so the friend sees the same counts
        api()

        // When
        val friend = jsonClient(sessions.signIn(TestSessions.FRIEND_GOOGLE_TOKEN).tokens.accessToken)
        val response = friend.get("$API_V1/api-usage?range=hour").body<ApiUsageResponse>()

        // Then
        assertEquals(1, response.providers.single().statuses.single().used)
    }
}
