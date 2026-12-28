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
import com.guturner.longbox.server.StandIns.Companion.FRIEND_GOOGLE_TOKEN
import com.guturner.longbox.server.containers
import com.guturner.longbox.server.givenContainer
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.library
import com.guturner.longbox.server.longboxServer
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
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ContainerRoutesTest {

    @Test
    fun testContainersRequireSignIn() = longboxServer {
        // When
        val read = jsonClient().get("$API_V1/containers")
        val write = jsonClient().put("$API_V1/containers/library-sort") { jsonBody(LibrarySortDto()) }

        // Then
        assertEquals(HttpStatusCode.Unauthorized, read.status)
        assertEquals(HttpStatusCode.Unauthorized, write.status)
    }

    @Test
    fun testListReturnsOnlyYourContainers() = longboxServer {
        // Given
        val client = signedIn()
        val friend = signedIn(FRIEND_GOOGLE_TOKEN)
        client.givenContainer("Mine", "LONG_BOX")
        friend.givenContainer("Theirs")

        // When
        val response = client.get("$API_V1/containers")

        // Then
        val containers = response.body<ContainerListResponse>().containers
        assertEquals(listOf("Mine"), containers.map { it.name })
        assertEquals("LONG_BOX", containers.single().kind)
    }

    @Test
    fun testCreateContainer() = longboxServer {
        // Given
        val client = signedIn()

        // When
        val response = client.post("$API_V1/containers") { jsonBody(CreateContainerRequest("Long Box 1", "LONG_BOX")) }

        // Then
        assertEquals(HttpStatusCode.Created, response.status)
        val created = response.body<ContainerDto>()
        assertEquals("Long Box 1", created.name)
        assertEquals("LONG_BOX", created.kind)
    }

    @Test
    fun testCreateWithUnknownKindIsBadRequest() = longboxServer {
        // Given
        val client = signedIn()

        // When
        val response = client.post("$API_V1/containers") { jsonBody(CreateContainerRequest("Crate", "CRATE")) }

        // Then: the user's mistake, not a server or catalog failure
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(ApplicationErrorDto("bad_request", "Unknown container kind."), response.body<ApplicationErrorDto>())
        assertTrue(client.containers().isEmpty())
    }

    @Test
    fun testMalformedBodyIsBadRequest() = longboxServer {
        // Given
        val client = signedIn()

        // When
        val response = client.post("$API_V1/containers") {
            contentType(ContentType.Application.Json)
            setBody("""{"name": 42""")
        }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testRenameContainer() = longboxServer {
        // Given
        val client = signedIn()
        val container = client.givenContainer("Old Name")

        // When
        val response = client.patch("$API_V1/containers/${container.id}") { jsonBody(RenameContainerRequest("New Name")) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("New Name", response.body<ContainerDto>().name)
    }

    @Test
    fun testSetAndClearLabel() = longboxServer {
        // Given
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")

        // When: set
        val set = client.patch("$API_V1/containers/${box.id}/label") {
            jsonBody(UpdateContainerLabelRequest(logo = "BATMAN", text = "BATMAN", textPosition = "BELOW", showInQr = false))
        }

        // Then
        val labelled = set.body<ContainerDto>()
        assertEquals("BATMAN", labelled.labelLogo)
        assertEquals("BELOW", labelled.labelTextPosition)
        assertEquals(false, labelled.labelShowInQr)

        // When: cleared (no logo)
        val cleared = client.patch("$API_V1/containers/${box.id}/label") { jsonBody(UpdateContainerLabelRequest()) }

        // Then
        assertNull(cleared.body<ContainerDto>().labelLogo)
    }

    @Test
    fun testUnknownLabelLogoChangesNothing() = longboxServer {
        // Given
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")

        // When
        val response = client.patch("$API_V1/containers/${box.id}/label") { jsonBody(UpdateContainerLabelRequest(logo = "SPAWN")) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertNull(client.containers().single().labelLogo)
    }

    @Test
    fun testDeleteContainer() = longboxServer {
        // Given
        val client = signedIn()
        val container = client.givenContainer()

        // When
        val first = client.delete("$API_V1/containers/${container.id}")
        val second = client.delete("$API_V1/containers/${container.id}")

        // Then
        assertEquals(HttpStatusCode.NoContent, first.status)
        assertEquals(HttpStatusCode.NotFound, second.status)
    }

    @Test
    fun testReorderContainers() = longboxServer {
        // Given
        val client = signedIn()
        val a = client.givenContainer("A")
        val b = client.givenContainer("B")

        // When
        val response = client.put("$API_V1/containers/order") { jsonBody(ReorderContainersRequest(listOf(b.id, a.id))) }

        // Then
        assertEquals(HttpStatusCode.NoContent, response.status)
        assertEquals(listOf("B", "A"), client.get("$API_V1/containers").body<ContainerListResponse>().containers.map { it.name })
    }

    @Test
    fun testReorderWithMalformedIdIsBadRequest() = longboxServer {
        // Given
        val client = signedIn()

        // When
        val response = client.put("$API_V1/containers/order") { jsonBody(ReorderContainersRequest(listOf("not-a-uuid"))) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testUpdateLayoutReturnsTheSavedShelves() = longboxServer {
        // Given
        val client = signedIn()
        val a = client.givenContainer("A")
        val b = client.givenContainer("B")

        // When
        val response = client.put("$API_V1/containers/layout") { jsonBody(UpdateContainerLayoutRequest(listOf(null, b.id, a.id))) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf("B" to 2, "A" to 3), response.body<ContainerListResponse>().containers.map { it.name to it.sortOrder })
    }

    @Test
    fun testUpdateLayoutWithMalformedIdIsBadRequest() = longboxServer {
        // Given
        val client = signedIn()

        // When
        val response = client.put("$API_V1/containers/layout") { jsonBody(UpdateContainerLayoutRequest(listOf("not-a-uuid"))) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testMoveComicIntoBox() = longboxServer {
        // Given
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")
        val entryId = givenComic()

        // When
        val response = client.post("$API_V1/containers/${box.id}/entries") {
            jsonBody(MoveComicBookCollectionEntryToContainerRequest(entryId))
        }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        val entry = response.body<ComicBookCollectionEntryDto>()
        assertEquals("IN_BOX", entry.state)
        assertEquals(box.id, entry.containerId)
    }

    @Test
    fun testMoveIntoMissingContainerIsNotFound() = longboxServer {
        // Given
        val client = signedIn()

        // When
        val response = client.post("$API_V1/containers/${UUID.randomUUID()}/entries") {
            jsonBody(MoveComicBookCollectionEntryToContainerRequest(UUID.randomUUID().toString()))
        }

        // Then
        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun testRemoveComicFromContainer() = longboxServer {
        // Given
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")
        val entryId = givenComic(box)

        // When
        val response = client.delete("$API_V1/containers/${box.id}/entries/$entryId")

        // Then
        assertEquals(HttpStatusCode.NoContent, response.status)
        assertNull(client.library().single().containerId)
    }

    @Test
    fun testAContainersComicOrderIsSharedWithEveryDevice() = longboxServer {
        // Given
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")
        val levels = listOf(EntrySortLevelDto("TITLE"), EntrySortLevelDto("ISSUE_NUMBER", ascending = false))

        // When
        val response = client.put("$API_V1/containers/${box.id}/entry-sort") { jsonBody(UpdateContainerEntrySortRequest(levels)) }

        // Then: another device listing the containers gets the same order
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(levels, response.body<ContainerDto>().entrySort)
        assertEquals(levels, client.get("$API_V1/containers").body<ContainerListResponse>().containers.single().entrySort)
    }

    @Test
    fun testAnInvalidComicOrderIsRefused() = longboxServer {
        // Given
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")

        // When
        val response = client.put("$API_V1/containers/${box.id}/entry-sort") {
            jsonBody(UpdateContainerEntrySortRequest(listOf(EntrySortLevelDto("SHOE_SIZE"))))
        }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testTheLibrarysOrderChosenOnOneDeviceComesWithTheListOnAnother() = longboxServer {
        // Given (FIX-99)
        val phone = signedIn()
        val desktop = signedIn()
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
    fun testAnInvalidLibraryOrderIsRefused() = longboxServer {
        // Given
        val client = signedIn()

        // When
        val response = client.put("$API_V1/containers/library-sort") { jsonBody(LibrarySortDto(listOf(EntrySortLevelDto("SHOE_SIZE")))) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("Unknown sort field.", response.body<ApplicationErrorDto>().message)
        assertEquals(LibrarySortDto(), client.get("$API_V1/containers").body<ContainerListResponse>().librarySort)
    }

    @Test
    fun testTheListFailsWhenTheLibrarysOrderCantBeRead() = longboxServer(breakable = true) {
        // Given
        val client = signedIn()
        loseTable("library_sort")

        // When
        val response = client.get("$API_V1/containers")

        // Then: an error, not the list without the user's order
        assertEquals(HttpStatusCode.BadGateway, response.status)
    }

    @Test
    fun testDividersAreAddedChangedMovedAndTakenOut() = longboxServer {
        // Given (FEAT-47)
        val client = signedIn()
        val box = client.givenContainer("Event Box", "SHORT_BOX")
        repeat(3) { givenComic(box) }
        val path = "$API_V1/containers/${box.id}/dividers"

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
    fun testADividerInAStackIsBadRequest() = longboxServer {
        // Given
        val client = signedIn()
        val stack = client.givenContainer("To Read", "STACK")

        // When
        val response = client.post("$API_V1/containers/${stack.id}/dividers") { jsonBody(SaveComicBookDividerRequest(color = "BLACK")) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testContainerAndEntryIdsThatArentIdsAreNotFound() = longboxServer {
        // Given: the routes parse ids, so the service never sees one that can't exist
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")

        // When
        val responses = listOf(
            client.patch("$API_V1/containers/not-a-uuid") { jsonBody(RenameContainerRequest("New Name")) },
            client.patch("$API_V1/containers/not-a-uuid/label") { jsonBody(UpdateContainerLabelRequest(logo = null)) },
            client.delete("$API_V1/containers/not-a-uuid"),
            client.put("$API_V1/containers/not-a-uuid/entry-sort") { jsonBody(UpdateContainerEntrySortRequest(emptyList())) },
            client.post("$API_V1/containers/not-a-uuid/entries") { jsonBody(MoveComicBookCollectionEntryToContainerRequest(UUID.randomUUID().toString())) },
            client.post("$API_V1/containers/${box.id}/entries") { jsonBody(MoveComicBookCollectionEntryToContainerRequest("not-a-uuid")) },
            client.delete("$API_V1/containers/${box.id}/entries/not-a-uuid"),
            client.post("$API_V1/containers/not-a-uuid/dividers") { jsonBody(SaveComicBookDividerRequest("", "BLACK", 0)) },
            client.put("$API_V1/containers/${box.id}/dividers/nor-this") { jsonBody(SaveComicBookDividerRequest("", "BLACK", 0)) },
            client.put("$API_V1/containers/not-a-uuid/dividers/${UUID.randomUUID()}/position") { jsonBody(MoveComicBookDividerRequest(0)) },
            client.put("$API_V1/containers/${box.id}/dividers/nor-this/position") { jsonBody(MoveComicBookDividerRequest(0)) },
            client.delete("$API_V1/containers/not-a-uuid/dividers/nor-this"),
            client.delete("$API_V1/containers/${box.id}/dividers/nor-this"),
        )

        // Then
        responses.forEach { assertEquals(HttpStatusCode.NotFound, it.status, it.call.request.url.encodedPath) }
        assertTrue(client.containers().single().dividers.isEmpty())
    }

    @Test
    fun testADividerInAColourTheAppDoesntKnowIsABadRequest() = longboxServer {
        // Given
        val client = signedIn()
        val box = client.givenContainer("Box", "SHORT_BOX")

        // When
        val response = client.post("$API_V1/containers/${box.id}/dividers") { jsonBody(SaveComicBookDividerRequest("", "TEAL", 0)) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("That isn't one of the divider colours.", response.body<ApplicationErrorDto>().message)
        assertTrue(client.containers().single().dividers.isEmpty())
    }

    @Test
    fun testWhenTheDatabaseTakesNoChangesEachSaysSoWithoutSayingHow() = longboxServer(breakable = true) {
        // Given: it still answers questions, so sign-in and reads work
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")
        val path = "$API_V1/containers"
        refuseWritesTo("container", "container_divider", "library_sort")

        // When
        val responses = listOf(
            client.post(path) { jsonBody(CreateContainerRequest("Long Box 1", "LONG_BOX")) },
            client.put("$path/library-sort") { jsonBody(LibrarySortDto()) },
            client.put("$path/order") { jsonBody(ReorderContainersRequest(listOf(box.id))) },
            client.put("$path/layout") { jsonBody(UpdateContainerLayoutRequest(listOf(box.id))) },
            client.patch("$path/${box.id}") { jsonBody(RenameContainerRequest("New Name")) },
            client.patch("$path/${box.id}/label") { jsonBody(UpdateContainerLabelRequest()) },
            client.put("$path/${box.id}/entry-sort") { jsonBody(UpdateContainerEntrySortRequest(emptyList())) },
            client.post("$path/${box.id}/dividers") { jsonBody(SaveComicBookDividerRequest("", "BLACK", 0)) },
        )

        // Then
        responses.forEach { response ->
            assertEquals(HttpStatusCode.BadGateway, response.status, response.call.request.url.encodedPath)
            assertEquals(ApplicationErrorDto("upstream_error", "Catalog error"), response.body<ApplicationErrorDto>())
        }
    }

    @Test
    fun testWhatIsntThereIsNotFound() = longboxServer {
        // Given
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")
        val gone = "$API_V1/containers/${UUID.randomUUID()}"

        // When
        val responses = listOf(
            client.patch(gone) { jsonBody(RenameContainerRequest("New Name")) },
            client.patch("$gone/label") { jsonBody(UpdateContainerLabelRequest()) },
            client.put("$gone/entry-sort") { jsonBody(UpdateContainerEntrySortRequest(emptyList())) },
            client.post("$gone/dividers") { jsonBody(SaveComicBookDividerRequest("", "BLACK", 0)) },
            client.delete("$API_V1/containers/${box.id}/dividers/${UUID.randomUUID()}"),
            client.delete("$API_V1/containers/${box.id}/entries/${UUID.randomUUID()}"),
        )

        // Then
        responses.forEach { assertEquals(HttpStatusCode.NotFound, it.status, it.call.request.url.encodedPath) }
    }

    @Test
    fun testALabelWithoutTextOrWithAPlaceForItTheServerDoesntKnowShowsJustTheLogo() = longboxServer {
        // Given
        val client = signedIn()
        val box = client.givenContainer("Box", "LONG_BOX")

        // When: from an app newer than the server
        val response = client.patch("$API_V1/containers/${box.id}/label") {
            jsonBody(UpdateContainerLabelRequest(logo = "BATMAN", text = null, textPosition = "DIAGONAL"))
        }

        // Then
        val saved = client.containers().single()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(Triple("BATMAN", null, "NONE"), Triple(saved.labelLogo, saved.labelText, saved.labelTextPosition))
    }
}
