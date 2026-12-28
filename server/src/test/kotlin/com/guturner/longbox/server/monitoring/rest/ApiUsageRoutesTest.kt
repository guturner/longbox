package com.guturner.longbox.server.monitoring.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.monitoring.dtos.ApiUsageResponse
import com.guturner.longbox.server.ABSOLUTE_BATMAN_1
import com.guturner.longbox.server.FakeMetron
import com.guturner.longbox.server.ServerUnderTest
import com.guturner.longbox.server.StandIns.Companion.FRIEND_GOOGLE_TOKEN
import com.guturner.longbox.server.common.IntegrationsConfig
import com.guturner.longbox.server.longboxServer
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class ApiUsageRoutesTest {

    /** With Longbox's own settings for Metron, once one comic has been looked up there. */
    private fun longbox(test: suspend ServerUnderTest.() -> Unit) = longboxServer({ it.copy(integrations = IntegrationsConfig()) }) {
        outside.now = Instant.now() // stopped, so the minute it's counted in doesn't pass
        metron.issues += FakeMetron.Issue(140_000, ABSOLUTE_BATMAN_1, "Absolute Batman", "1")
        signedIn().get("$API_V1/comics/140000")
        test()
    }

    @Test
    fun testUsageNeedsSignIn() = longbox {
        // When
        val response = jsonClient().get("$API_V1/api-usage")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testUsageIsTheLastDayUnlessAsked() = longbox {
        // When
        val day = signedIn().get("$API_V1/api-usage").body<ApiUsageResponse>()
        val hour = signedIn().get("$API_V1/api-usage?range=hour").body<ApiUsageResponse>()

        // Then: the server's limits, with what it counted
        assertEquals("day", day.range)
        assertEquals(96, day.bucketStarts.size)
        assertEquals(60, hour.bucketStarts.size)
        val metron = hour.providers.single()
        assertEquals("metron", metron.provider)
        assertEquals(mapOf("burst" to 18, "sustained" to 4_500), metron.limits.associate { it.key to it.blockAt })
        assertEquals(listOf(1, 1), metron.statuses.map { it.used })
        assertEquals(setOf("ESTIMATED"), metron.statuses.map { it.source }.toSet())
        assertEquals("SUCCEEDED", metron.requests.single().outcome)
    }

    @Test
    fun testAnUnknownRangeIsABadRequest() = longbox {
        // When
        val response = signedIn().get("$API_V1/api-usage?range=year")

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testEverySignedInUserSeesTheSameServerWideUsage() = longbox {
        // Given: the keys are the server's, so the friend sees the same counts

        // When
        val friend = signedIn(FRIEND_GOOGLE_TOKEN)
        val response = friend.get("$API_V1/api-usage?range=hour").body<ApiUsageResponse>()

        // Then
        assertEquals(listOf(1, 1), response.providers.single().statuses.map { it.used })
    }
}
