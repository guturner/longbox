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
import com.guturner.longbox.server.ServerUnderTest
import com.guturner.longbox.server.StandIns.Companion.FRIEND_GOOGLE_TOKEN
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.longboxServer
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class PullListRoutesTest {

    private val dc = PullListEntryDto.Publisher("DC Comics")
    private val pickedUp = PullListMarkDto("2024-10-02", 7, PullListMarkKind.PICKED_UP)

    /** Runs [test] in the week of 9 October 2024, since marks from long before the server's today are dropped. */
    private fun longbox(test: suspend ServerUnderTest.() -> Unit) = longboxServer {
        outside.now = Instant.parse("2024-10-09T12:00:00Z")
        test()
    }

    @Test
    fun testThePullListRequiresSignIn() = longbox {
        // When
        val read = jsonClient().get("$API_V1/pull-list")
        val write = jsonClient().post("$API_V1/pull-list/changes") { jsonBody(PullListChangesRequest(emptyList())) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, read.status)
        assertEquals(HttpStatusCode.Unauthorized, write.status)
    }

    @Test
    fun testChangesFromOneDeviceShowOnAnother() = longbox {
        // Given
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
    fun testEachAccountHasItsOwnPullList() = longbox {
        // Given
        signedIn().post("$API_V1/pull-list/changes") { jsonBody(PullListChangesRequest(listOf(PullListChangeDto.AddEntry(dc)))) }

        // When
        val friends = signedIn(FRIEND_GOOGLE_TOKEN).get("$API_V1/pull-list")

        // Then
        assertEquals(PullListResponse(), friends.body<PullListResponse>())
    }

    @Test
    fun testInvalidChangesAreABadRequest() = longbox {
        // When
        val response = signedIn().post("$API_V1/pull-list/changes") {
            jsonBody(PullListChangesRequest(listOf(PullListChangeDto.Mark(pickedUp.copy(weekStart = "soon"), marked = true))))
        }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("bad_request", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testMoreChangesThanADeviceWouldSendAreRefusedUnread() = longbox {
        // Given
        val changes = List(PullList.MAX_CHANGES + 1) { PullListChangeDto.Mark(pickedUp, marked = true) }

        // When
        val response = signedIn().post("$API_V1/pull-list/changes") { jsonBody(PullListChangesRequest(changes)) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("Too many pull list changes at once.", response.body<ApplicationErrorDto>().message)
    }
}
