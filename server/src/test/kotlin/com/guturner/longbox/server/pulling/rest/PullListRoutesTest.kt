package com.guturner.longbox.server.pulling.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListChangesRequest
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind
import com.guturner.longbox.contract.pulling.dtos.PullListResponse
import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.server.FakePullListStore
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.TestSessions.Companion.FRIEND_GOOGLE_TOKEN
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import com.guturner.longbox.server.pulling.services.PullListService
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class PullListRoutesTest {

    private val sessions = TestSessions()
    private val service = PullListService(FakePullListStore()) { LocalDate.of(2024, 10, 9) }

    private val dc = PullListEntryDto.Publisher("DC Comics")
    private val pickedUp = PullListMarkDto("2024-10-02", 7, PullListMarkKind.PICKED_UP)

    private fun ApplicationTestBuilder.api() = longboxApi(sessions.tokens) { pullListRoutes(service) }

    private suspend fun ApplicationTestBuilder.signedIn(googleToken: String = TestSessions.OWNER_GOOGLE_TOKEN): HttpClient =
        jsonClient(sessions.signIn(googleToken).tokens.accessToken)

    @Test
    fun testThePullListRequiresSignIn() = testApplication {
        // Given
        api()

        // When
        val read = jsonClient().get("$API_V1/pull-list")
        val write = jsonClient().post("$API_V1/pull-list/changes") { jsonBody(PullListChangesRequest(emptyList())) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, read.status)
        assertEquals(HttpStatusCode.Unauthorized, write.status)
    }

    @Test
    fun testChangesFromOneDeviceShowOnAnother() = testApplication {
        // Given
        api()
        val phone = signedIn()
        val desktop = signedIn()

        // When
        val saved = phone.post("$API_V1/pull-list/changes") {
            jsonBody(PullListChangesRequest(listOf(PullListChangeDto.AddEntry(dc), PullListChangeDto.Mark(pickedUp, marked = true))))
        }
        val seen = desktop.get("$API_V1/pull-list")

        // Then
        val expected = PullListResponse(entries = listOf(dc), marks = listOf(pickedUp))
        assertEquals(HttpStatusCode.OK, saved.status)
        assertEquals(expected, saved.body<PullListResponse>())
        assertEquals(expected, seen.body<PullListResponse>())
    }

    @Test
    fun testEachAccountHasItsOwnPullList() = testApplication {
        // Given
        api()
        signedIn().post("$API_V1/pull-list/changes") { jsonBody(PullListChangesRequest(listOf(PullListChangeDto.AddEntry(dc)))) }

        // When
        val friends = signedIn(FRIEND_GOOGLE_TOKEN).get("$API_V1/pull-list")

        // Then
        assertEquals(PullListResponse(), friends.body<PullListResponse>())
    }

    @Test
    fun testInvalidChangesAreABadRequest() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().post("$API_V1/pull-list/changes") {
            jsonBody(PullListChangesRequest(listOf(PullListChangeDto.Mark(pickedUp.copy(weekStart = "soon"), marked = true))))
        }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("bad_request", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testMoreChangesThanADeviceWouldSendAreRefusedUnread() = testApplication {
        // Given
        api()
        val changes = List(PullList.MAX_CHANGES + 1) { PullListChangeDto.Mark(pickedUp, marked = true) }

        // When
        val response = signedIn().post("$API_V1/pull-list/changes") { jsonBody(PullListChangesRequest(changes)) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("Too many pull list changes at once.", response.body<ApplicationErrorDto>().message)
    }
}
