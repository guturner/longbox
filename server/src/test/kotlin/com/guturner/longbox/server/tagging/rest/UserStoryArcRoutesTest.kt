package com.guturner.longbox.server.tagging.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.tagging.dtos.AttachUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcDto
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcListResponse
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcSortDto
import com.guturner.longbox.server.MockUserStoryArcStore
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.TestSessions.Companion.FRIEND_GOOGLE_TOKEN
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import com.guturner.longbox.server.tagging.services.UserStoryArcService
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FEAT-33: the arcs list is the account's, the same on every device. */
class UserStoryArcRoutesTest {

    private val sessions = TestSessions()
    private val store = MockUserStoryArcStore()
    private val service = UserStoryArcService(store)

    private val knightfall = SaveUserStoryArcRequest("Knightfall", "Bane breaks the Bat.", color = "RED", catalogId = 42)

    private fun ApplicationTestBuilder.api() = longboxApi(sessions.tokens) { userStoryArcRoutes(service) }

    private suspend fun ApplicationTestBuilder.signedIn(googleToken: String = TestSessions.OWNER_GOOGLE_TOKEN): HttpClient =
        jsonClient(sessions.signIn(googleToken).tokens.accessToken)

    private suspend fun HttpClient.create(request: SaveUserStoryArcRequest = knightfall): UserStoryArcDto =
        post("$API_V1/story-arcs") { jsonBody(request) }.body()

    @Test
    fun testTheArcsListRequiresSignIn() = testApplication {
        // Given
        api()

        // When
        val read = jsonClient().get("$API_V1/story-arcs")
        val write = jsonClient().post("$API_V1/story-arcs") { jsonBody(knightfall) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, read.status)
        assertEquals(HttpStatusCode.Unauthorized, write.status)
    }

    @Test
    fun testAnArcSavedOnOneDeviceShowsOnAnother() = testApplication {
        // Given
        api()
        val phone = signedIn()
        val desktop = signedIn()

        // When
        val created = phone.post("$API_V1/story-arcs") { jsonBody(knightfall) }
        val seen = desktop.get("$API_V1/story-arcs").body<UserStoryArcListResponse>()

        // Then
        assertEquals(HttpStatusCode.Created, created.status)
        val arc = created.body<UserStoryArcDto>()
        assertEquals(UserStoryArcDto(arc.id, "Knightfall", "Bane breaks the Bat.", null, "RED", 42), arc)
        assertEquals(UserStoryArcListResponse(listOf(arc)), seen)
    }

    @Test
    fun testEachAccountHasItsOwnList() = testApplication {
        // Given
        api()
        signedIn().create()

        // When
        val friends = signedIn(FRIEND_GOOGLE_TOKEN).get("$API_V1/story-arcs").body<UserStoryArcListResponse>()

        // Then
        assertTrue(friends.arcs.isEmpty())
    }

    @Test
    fun testAnInvalidArcIsRefusedWithAReason() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().post("$API_V1/story-arcs") { jsonBody(SaveUserStoryArcRequest(" ")) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("Give the arc a name.", response.body<ApplicationErrorDto>().message)
    }

    @Test
    fun testUpdateAndDelete() = testApplication {
        // Given
        api()
        val client = signedIn()
        val arc = client.create()

        // When
        val updated = client.put("$API_V1/story-arcs/${arc.id}") { jsonBody(knightfall.copy(color = "GREEN")) }
        val deleted = client.delete("$API_V1/story-arcs/${arc.id}")
        val deletedAgain = client.delete("$API_V1/story-arcs/${arc.id}")

        // Then
        assertEquals("GREEN", updated.body<UserStoryArcDto>().color)
        assertEquals(HttpStatusCode.NoContent, deleted.status)
        assertEquals(HttpStatusCode.NotFound, deletedAgain.status)
    }

    @Test
    fun testAFriendCantChangeYourArc() = testApplication {
        // Given
        api()
        val arc = signedIn().create()
        val friend = signedIn(FRIEND_GOOGLE_TOKEN)

        // When
        val update = friend.put("$API_V1/story-arcs/${arc.id}") { jsonBody(knightfall.copy(name = "Mine now")) }
        val delete = friend.delete("$API_V1/story-arcs/${arc.id}")

        // Then
        assertEquals(HttpStatusCode.NotFound, update.status)
        assertEquals(HttpStatusCode.NotFound, delete.status)
    }

    @Test
    fun testAttachAndDetach() = testApplication {
        // Given
        api()
        val session = sessions.signIn()
        val client = jsonClient(session.tokens.accessToken)
        val entry = UUID.randomUUID()
        store.entriesOf[session.user.id] = mutableSetOf(entry)
        val arc = client.create()

        // When
        val attached = client.post("$API_V1/story-arcs/${arc.id}/entries") { jsonBody(AttachUserStoryArcRequest(listOf(entry.toString()))) }
        val afterAttach = store.attached.toSet()
        val detached = client.delete("$API_V1/story-arcs/${arc.id}/entries/$entry")

        // Then
        assertEquals(HttpStatusCode.NoContent, attached.status)
        assertEquals(setOf(UUID.fromString(arc.id) to entry), afterAttach)
        assertEquals(HttpStatusCode.NoContent, detached.status)
        assertTrue(store.attached.isEmpty())
    }

    @Test
    fun testAttachingAnUnsyncedComicIsRefused() = testApplication {
        // Given
        api()
        val client = signedIn()
        val arc = client.create()

        // When
        val response = client.post("$API_V1/story-arcs/${arc.id}/entries") { jsonBody(AttachUserStoryArcRequest(listOf("local-1"))) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testASortChosenOnOneDeviceComesWithTheListOnAnother() = testApplication {
        // Given
        api()
        val phone = signedIn()
        val desktop = signedIn()
        val byNameDescending = UserStoryArcSortDto("NAME", ascending = false)

        // When
        val before = desktop.get("$API_V1/story-arcs").body<UserStoryArcListResponse>()
        val saved = phone.put("$API_V1/story-arcs/sort") { jsonBody(byNameDescending) }
        val after = desktop.get("$API_V1/story-arcs").body<UserStoryArcListResponse>()

        // Then: none until one's chosen, so a device uses its default
        assertNull(before.sort)
        assertEquals(HttpStatusCode.OK, saved.status)
        assertEquals(byNameDescending, saved.body<UserStoryArcSortDto>())
        assertEquals(byNameDescending, after.sort)
    }

    @Test
    fun testEachAccountHasItsOwnSort() = testApplication {
        // Given
        api()
        signedIn().put("$API_V1/story-arcs/sort") { jsonBody(UserStoryArcSortDto("NAME")) }

        // When
        val friends = signedIn(FRIEND_GOOGLE_TOKEN).get("$API_V1/story-arcs").body<UserStoryArcListResponse>()

        // Then
        assertNull(friends.sort)
    }

    @Test
    fun testASortByAnUnknownFieldIsRefused() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When
        val response = client.put("$API_V1/story-arcs/sort") { jsonBody(UserStoryArcSortDto("PUBLISHER")) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("Arcs can be sorted by name or alias.", response.body<ApplicationErrorDto>().message)
        assertNull(client.get("$API_V1/story-arcs").body<UserStoryArcListResponse>().sort)
    }

    @Test
    fun testSavingASortRequiresSignIn() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().put("$API_V1/story-arcs/sort") { jsonBody(UserStoryArcSortDto("NAME")) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testTheListFailsWhenTheSortCantBeRead() = testApplication {
        // Given
        api()
        val client = signedIn()
        client.create()
        store.sortFailure = IllegalStateException("database down")

        // When
        val response = client.get("$API_V1/story-arcs")

        // Then: an error, not the list without the user's order
        assertEquals(HttpStatusCode.BadGateway, response.status)
    }

    @Test
    fun testArcAndComicIdsThatArentIdsAreRefused() = testApplication {
        // Given: the routes parse ids, so the service never sees one that can't exist
        api()
        val client = signedIn()
        val arc = client.create()

        // When
        val notFound = listOf(
            client.put("$API_V1/story-arcs/not-a-uuid") { jsonBody(knightfall) },
            client.delete("$API_V1/story-arcs/not-a-uuid"),
            client.post("$API_V1/story-arcs/nope/entries") { jsonBody(AttachUserStoryArcRequest(listOf(UUID.randomUUID().toString()))) },
            client.delete("$API_V1/story-arcs/nope/entries/${UUID.randomUUID()}"),
            client.delete("$API_V1/story-arcs/${arc.id}/entries/nope"),
        )
        val unsynced = client.post("$API_V1/story-arcs/${arc.id}/entries") { jsonBody(AttachUserStoryArcRequest(listOf("local-123"))) }

        // Then: a comic that hasn't synced has only a device id, so it can't be attached yet
        notFound.forEach { assertEquals(HttpStatusCode.NotFound, it.status, it.call.request.url.encodedPath) }
        assertEquals(HttpStatusCode.BadRequest, unsynced.status)
        assertEquals("One of those comics hasn't synced yet.", unsynced.body<ApplicationErrorDto>().message)
    }

    @Test
    fun testAnArcInAColourTheAppDoesntKnowIsABadRequest() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When
        val response = client.post("$API_V1/story-arcs") { jsonBody(knightfall.copy(color = "TEAL")) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("That isn't one of the arc colours.", response.body<ApplicationErrorDto>().message)
    }
}
