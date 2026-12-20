package com.guturner.longbox.server.sorting.rest

import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.sorting.dtos.ComicBookDividerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerDto
import com.guturner.longbox.contract.sorting.dtos.ContainerListResponse
import com.guturner.longbox.contract.sorting.dtos.CreateContainerRequest
import com.guturner.longbox.contract.sorting.dtos.EntrySortLevelDto
import com.guturner.longbox.contract.sorting.dtos.LibrarySortDto
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookCollectionEntryToContainerRequest
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.dtos.RenameContainerRequest
import com.guturner.longbox.contract.sorting.dtos.ReorderContainersRequest
import com.guturner.longbox.contract.sorting.dtos.SaveComicBookDividerRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerEntrySortRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLabelRequest
import com.guturner.longbox.contract.sorting.dtos.UpdateContainerLayoutRequest
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.server.MockContainerStore
import com.guturner.longbox.server.RecordingContainerEventPublisher
import com.guturner.longbox.server.RecordingEventPublisher
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.TestSessions.Companion.FRIEND_GOOGLE_TOKEN
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import com.guturner.longbox.server.sorting.services.ContainerService
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContainerRoutesTest {

    private val sessions = TestSessions()
    private val store = MockContainerStore()
    private val service = ContainerService(store, RecordingEventPublisher(), RecordingContainerEventPublisher())

    private fun ApplicationTestBuilder.api() = longboxApi(sessions.tokens) { containerRoutes(service) }

    /** Signs in as the owner (or [googleToken]) and returns a client that sends that bearer token, plus the user's id. */
    private suspend fun ApplicationTestBuilder.signedIn(googleToken: String = TestSessions.OWNER_GOOGLE_TOKEN): Pair<HttpClient, UUID> {
        val session = sessions.signIn(googleToken)
        return jsonClient(session.tokens.accessToken) to session.user.id
    }

    @Test
    fun testContainersRequireSignIn() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().get("$API_V1/containers")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testListReturnsOnlyYourContainers() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val (_, friendId) = signedIn(FRIEND_GOOGLE_TOKEN)
        store.givenContainer(userId, "Mine", ContainerKind.LONG_BOX)
        store.givenContainer(friendId, "Theirs")

        // When
        val response = client.get("$API_V1/containers")

        // Then
        val containers = response.body<ContainerListResponse>().containers
        assertEquals(listOf("Mine"), containers.map { it.name })
        assertEquals("LONG_BOX", containers.single().kind)
    }

    @Test
    fun testCreateContainer() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When
        val response = client.post("$API_V1/containers") { jsonBody(CreateContainerRequest("Long Box 1", "LONG_BOX")) }

        // Then
        assertEquals(HttpStatusCode.Created, response.status)
        val created = response.body<ContainerDto>()
        assertEquals("Long Box 1", created.name)
        assertEquals("LONG_BOX", created.kind)
    }

    @Test
    fun testCreateWithUnknownKindIsBadRequest() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When
        val response = client.post("$API_V1/containers") { jsonBody(CreateContainerRequest("Crate", "CRATE")) }

        // Then: the user's mistake, not a server or catalog failure
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(ApplicationErrorDto("bad_request", "Unknown container kind."), response.body<ApplicationErrorDto>())
        assertTrue(store.containers.isEmpty())
    }

    @Test
    fun testCreateWithBlankNameNamesItself() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When: left unnamed (FEAT-37)
        val response = client.post("$API_V1/containers") { jsonBody(CreateContainerRequest("   ", "STACK")) }

        // Then: named from its titles later; for now, the placeholder
        assertEquals(HttpStatusCode.Created, response.status)
        val created = response.body<ContainerDto>()
        assertEquals("New Stack", created.name)
        assertTrue(created.autoNamed)
    }

    @Test
    fun testCreateWithTooLongNameIsBadRequest() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When
        val response = client.post("$API_V1/containers") { jsonBody(CreateContainerRequest("a".repeat(101), "STACK")) }

        // Then: a message the app can show as-is
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("Names can be up to 100 characters.", response.body<ApplicationErrorDto>().message)
    }

    @Test
    fun testMalformedBodyIsBadRequest() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When
        val response = client.post("$API_V1/containers") {
            contentType(ContentType.Application.Json)
            setBody("""{"name": 42""")
        }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testRenameContainer() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val container = store.givenContainer(userId, "Old Name")

        // When
        val response = client.patch("$API_V1/containers/${container.id.value}") { jsonBody(RenameContainerRequest("New Name")) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("New Name", response.body<ContainerDto>().name)
    }

    @Test
    fun testCannotRenameAnotherUsersContainer() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()
        val (_, friendId) = signedIn(FRIEND_GOOGLE_TOKEN)
        val theirs = store.givenContainer(friendId, "Theirs")

        // When
        val response = client.patch("$API_V1/containers/${theirs.id.value}") { jsonBody(RenameContainerRequest("Mine now")) }

        // Then: looks exactly like a container that doesn't exist
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals("Theirs", store.containers.getValue(UUID.fromString(theirs.id.value)).name)
    }

    @Test
    fun testSetAndClearLabel() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)

        // When: set
        val set = client.patch("$API_V1/containers/${box.id.value}/label") {
            jsonBody(UpdateContainerLabelRequest(logo = "BATMAN", text = "BATMAN", textPosition = "BELOW", showInQr = false))
        }

        // Then
        val labelled = set.body<ContainerDto>()
        assertEquals("BATMAN", labelled.labelLogo)
        assertEquals("BELOW", labelled.labelTextPosition)
        assertEquals(false, labelled.labelShowInQr)

        // When: cleared (no logo)
        val cleared = client.patch("$API_V1/containers/${box.id.value}/label") { jsonBody(UpdateContainerLabelRequest()) }

        // Then
        assertNull(cleared.body<ContainerDto>().labelLogo)
    }

    @Test
    fun testUnknownLabelLogoChangesNothing() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)

        // When
        val response = client.patch("$API_V1/containers/${box.id.value}/label") { jsonBody(UpdateContainerLabelRequest(logo = "SPAWN")) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertNull(store.containers.getValue(UUID.fromString(box.id.value)).label)
    }

    @Test
    fun testDeleteContainer() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val container = store.givenContainer(userId)

        // When
        val first = client.delete("$API_V1/containers/${container.id.value}")
        val second = client.delete("$API_V1/containers/${container.id.value}")

        // Then
        assertEquals(HttpStatusCode.NoContent, first.status)
        assertEquals(HttpStatusCode.NotFound, second.status)
    }

    @Test
    fun testReorderContainers() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val a = store.givenContainer(userId, "A")
        val b = store.givenContainer(userId, "B")

        // When
        val response = client.put("$API_V1/containers/order") { jsonBody(ReorderContainersRequest(listOf(b.id.value, a.id.value))) }

        // Then
        assertEquals(HttpStatusCode.NoContent, response.status)
        assertEquals(listOf(listOf(UUID.fromString(b.id.value), UUID.fromString(a.id.value))), store.reorders)
    }

    @Test
    fun testReorderWithMalformedIdChangesNothing() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When
        val response = client.put("$API_V1/containers/order") { jsonBody(ReorderContainersRequest(listOf("not-a-uuid"))) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(store.reorders.isEmpty())
    }

    @Test
    fun testUpdateLayoutReturnsTheSavedShelves() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val a = store.givenContainer(userId, "A")
        val b = store.givenContainer(userId, "B")

        // When
        val response = client.put("$API_V1/containers/layout") { jsonBody(UpdateContainerLayoutRequest(listOf(null, b.id.value, a.id.value))) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf("B" to 2, "A" to 3), response.body<ContainerListResponse>().containers.map { it.name to it.sortOrder })
    }

    @Test
    fun testUpdateLayoutWithMalformedIdChangesNothing() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When
        val response = client.put("$API_V1/containers/layout") { jsonBody(UpdateContainerLayoutRequest(listOf("not-a-uuid"))) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(store.layouts.isEmpty())
    }

    @Test
    fun testMoveComicIntoBox() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)
        val entryId = UUID.randomUUID()

        // When
        val response = client.post("$API_V1/containers/${box.id.value}/entries") {
            jsonBody(MoveComicBookCollectionEntryToContainerRequest(entryId.toString()))
        }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        val entry = response.body<ComicBookCollectionEntryDto>()
        assertEquals("IN_BOX", entry.state)
        assertEquals(box.id.value, entry.containerId)
    }

    @Test
    fun testMoveIntoMissingContainerIsNotFound() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When
        val response = client.post("$API_V1/containers/${UUID.randomUUID()}/entries") {
            jsonBody(MoveComicBookCollectionEntryToContainerRequest(UUID.randomUUID().toString()))
        }

        // Then
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun testRemoveComicFromContainer() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When
        val response = client.delete("$API_V1/containers/${UUID.randomUUID()}/entries/${UUID.randomUUID()}")

        // Then
        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun testAContainersComicOrderIsSharedWithEveryDevice() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)
        val levels = listOf(EntrySortLevelDto("TITLE"), EntrySortLevelDto("ISSUE_NUMBER", ascending = false))

        // When
        val response = client.put("$API_V1/containers/${box.id.value}/entry-sort") { jsonBody(UpdateContainerEntrySortRequest(levels)) }

        // Then: another device listing the containers gets the same order
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(levels, response.body<ContainerDto>().entrySort)
        assertEquals(levels, client.get("$API_V1/containers").body<ContainerListResponse>().containers.single().entrySort)
    }

    @Test
    fun testAnInvalidComicOrderIsRefused() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)

        // When
        val response = client.put("$API_V1/containers/${box.id.value}/entry-sort") {
            jsonBody(UpdateContainerEntrySortRequest(listOf(EntrySortLevelDto("SHOE_SIZE"))))
        }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testTheLibrarysOrderChosenOnOneDeviceComesWithTheListOnAnother() = testApplication {
        // Given (FIX-99)
        api()
        val (phone, _) = signedIn()
        val (desktop, _) = signedIn()
        val titleZToA = LibrarySortDto(listOf(EntrySortLevelDto("TITLE", ascending = false)))

        // When
        val before = desktop.get("$API_V1/containers").body<ContainerListResponse>()
        val saved = phone.put("$API_V1/containers/library-sort") { jsonBody(titleZToA) }
        val after = desktop.get("$API_V1/containers").body<ContainerListResponse>()

        // Then: the default until one's chosen
        assertEquals(LibrarySortDto(), before.librarySort)
        assertEquals(HttpStatusCode.OK, saved.status)
        assertEquals(titleZToA, saved.body<LibrarySortDto>())
        assertEquals(titleZToA, after.librarySort)
    }

    @Test
    fun testEachAccountHasItsOwnLibraryOrder() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()
        client.put("$API_V1/containers/library-sort") { jsonBody(LibrarySortDto(listOf(EntrySortLevelDto("TITLE")))) }

        // When
        val friends = signedIn(FRIEND_GOOGLE_TOKEN).first.get("$API_V1/containers").body<ContainerListResponse>()

        // Then
        assertEquals(LibrarySortDto(), friends.librarySort)
    }

    @Test
    fun testClearingTheLibrarysOrderGoesBackToTheDefault() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()
        client.put("$API_V1/containers/library-sort") { jsonBody(LibrarySortDto(listOf(EntrySortLevelDto("TITLE")))) }

        // When
        val response = client.put("$API_V1/containers/library-sort") { jsonBody(LibrarySortDto()) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(LibrarySortDto(), client.get("$API_V1/containers").body<ContainerListResponse>().librarySort)
    }

    @Test
    fun testAnInvalidLibraryOrderIsRefused() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()

        // When
        val response = client.put("$API_V1/containers/library-sort") { jsonBody(LibrarySortDto(listOf(EntrySortLevelDto("SHOE_SIZE")))) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("Unknown sort field.", response.body<ApplicationErrorDto>().message)
        assertEquals(LibrarySortDto(), client.get("$API_V1/containers").body<ContainerListResponse>().librarySort)
    }

    @Test
    fun testSavingTheLibrarysOrderRequiresSignIn() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().put("$API_V1/containers/library-sort") { jsonBody(LibrarySortDto()) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testTheListFailsWhenTheLibrarysOrderCantBeRead() = testApplication {
        // Given
        api()
        val (client, _) = signedIn()
        store.librarySortFailure = IllegalStateException("database down")

        // When
        val response = client.get("$API_V1/containers")

        // Then: an error, not the list without the user's order
        assertEquals(HttpStatusCode.BadGateway, response.status)
    }

    @Test
    fun testDividersAreAddedChangedMovedAndTakenOut() = testApplication {
        // Given (FEAT-47)
        api()
        val (client, userId) = signedIn()
        val box = store.givenContainer(userId, "Event Box", ContainerKind.SHORT_BOX)
        store.givenEntriesIn(box, 3)
        val path = "$API_V1/containers/${box.id.value}/dividers"

        // When
        val added = client.post(path) { jsonBody(SaveComicBookDividerRequest("1.1 Owls", "PINK", position = 1)) }
        val id = added.body<ContainerDto>().dividers.single().id
        val changed = client.put("$path/$id") { jsonBody(SaveComicBookDividerRequest("1.2 Joker", "GREEN")) }
        val moved = client.put("$path/$id/position") { jsonBody(MoveComicBookDividerRequest(3)) }
        val removed = client.delete("$path/$id")
        val again = client.delete("$path/$id")

        // Then: each answers the box as it now stands
        assertEquals(HttpStatusCode.Created, added.status)
        assertEquals(ComicBookDividerDto(id, "1.1 Owls", "PINK", 1), added.body<ContainerDto>().dividers.single())
        assertEquals(ComicBookDividerDto(id, "1.2 Joker", "GREEN", 1), changed.body<ContainerDto>().dividers.single())
        assertEquals(3, moved.body<ContainerDto>().dividers.single().position)
        assertTrue(removed.body<ContainerDto>().dividers.isEmpty())
        assertEquals(HttpStatusCode.NotFound, again.status)
    }

    @Test
    fun testADividerInAStackIsBadRequest() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val stack = store.givenContainer(userId, "To Read", ContainerKind.STACK)

        // When
        val response = client.post("$API_V1/containers/${stack.id.value}/dividers") { jsonBody(SaveComicBookDividerRequest(color = "BLACK")) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testContainerAndEntryIdsThatArentIdsAreNotFound() = testApplication {
        // Given: the routes parse ids, so the service never sees one that can't exist
        api()
        val (client, userId) = signedIn()
        val box = store.givenContainer(userId, "Box", ContainerKind.LONG_BOX)

        // When
        val responses = listOf(
            client.patch("$API_V1/containers/not-a-uuid") { jsonBody(RenameContainerRequest("New Name")) },
            client.patch("$API_V1/containers/not-a-uuid/label") { jsonBody(UpdateContainerLabelRequest(logo = null)) },
            client.delete("$API_V1/containers/not-a-uuid"),
            client.put("$API_V1/containers/not-a-uuid/entry-sort") { jsonBody(UpdateContainerEntrySortRequest(emptyList())) },
            client.post("$API_V1/containers/not-a-uuid/entries") { jsonBody(MoveComicBookCollectionEntryToContainerRequest(UUID.randomUUID().toString())) },
            client.post("$API_V1/containers/${box.id.value}/entries") { jsonBody(MoveComicBookCollectionEntryToContainerRequest("not-a-uuid")) },
            client.delete("$API_V1/containers/${box.id.value}/entries/not-a-uuid"),
            client.post("$API_V1/containers/not-a-uuid/dividers") { jsonBody(SaveComicBookDividerRequest("", "BLACK", 0)) },
            client.put("$API_V1/containers/${box.id.value}/dividers/nor-this") { jsonBody(SaveComicBookDividerRequest("", "BLACK", 0)) },
            client.put("$API_V1/containers/not-a-uuid/dividers/${UUID.randomUUID()}/position") { jsonBody(MoveComicBookDividerRequest(0)) },
            client.delete("$API_V1/containers/not-a-uuid/dividers/nor-this"),
        )

        // Then
        responses.forEach { assertEquals(HttpStatusCode.NotFound, it.status, it.call.request.url.encodedPath) }
        assertTrue(store.moves.isEmpty())
        assertTrue(store.containers.getValue(UUID.fromString(box.id.value)).dividers.isEmpty())
    }

    @Test
    fun testADividerInAColourTheAppDoesntKnowIsABadRequest() = testApplication {
        // Given
        api()
        val (client, userId) = signedIn()
        val box = store.givenContainer(userId, "Box", ContainerKind.SHORT_BOX)

        // When
        val response = client.post("$API_V1/containers/${box.id.value}/dividers") { jsonBody(SaveComicBookDividerRequest("", "TEAL", 0)) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("That isn't one of the divider colours.", response.body<ApplicationErrorDto>().message)
        assertTrue(store.containers.getValue(UUID.fromString(box.id.value)).dividers.isEmpty())
    }
}
