package com.guturner.longbox.data.sorting.repositories

import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.stores.InMemoryKeyValueStore
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.constants.ContainerLabelLogo
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * What every box change does when the server's answer is no use: refused, not JSON, or a box of a kind this version
 * of the app doesn't know (from a newer server). It says so rather than crashing, and shows nothing it wasn't told.
 */
class OfflineFirstContainerRepositoryServerErrorsTest {
    private val scope = TestScope(UnconfinedTestDispatcher())

    /** What the server answers every request with. */
    private var status = HttpStatusCode.OK
    private var body = ""

    private val repo = OfflineFirstContainerRepository(
        LongboxApiClient(
            MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) },
            "http://longbox.test",
            SessionTransport.CookieSession,
        ),
        InMemoryKeyValueStore(),
        scope,
    ) { 0L }

    private val box = ContainerId("box-1")
    private val divider = ComicBookDividerId("divider-1")
    private val entry = ComicBookCollectionEntryId("entry-1")

    /** Every change that answers with the box as it now stands. */
    private val boxChanges: List<Pair<String, suspend () -> Result<*>>> = listOf(
        "create" to { repo.createContainer("Long Box 1", ContainerKind.LONG_BOX) },
        "rename" to { repo.renameContainer(box, "Long Box 2") },
        "label" to { repo.updateContainerLabel(box, ContainerLabel(ContainerLabelLogo.DC)) },
        "entry sort" to { repo.updateContainerEntrySort(box, ComicBookCollectionSortSpec()) },
        "add divider" to { repo.addDivider(box, ComicBookDividerDraft("Prelude"), 0) },
        "update divider" to { repo.updateDivider(box, divider, ComicBookDividerDraft("Prelude")) },
        "move divider" to { repo.moveDivider(box, divider, 1) },
        "remove divider" to { repo.removeDivider(box, divider) },
    )

    /** Every change, whatever it answers with. */
    private val everyChange: List<Pair<String, suspend () -> Result<*>>> = boxChanges + listOf(
        "reorder" to { repo.reorderContainers(listOf(box)) },
        "delete" to { repo.deleteContainer(box) },
        "move entry in" to { repo.moveComicBookCollectionEntryToContainer(entry, box) },
        "take entry out" to { repo.removeComicBookCollectionEntryFromContainer(entry) },
    )

    @Test
    fun testARefusedChangeSaysWhy() = runTest {
        // Given
        status = HttpStatusCode.NotFound
        body = """{"code":"not_found","message":"No such container"}"""

        for ((name, change) in everyChange) {
            // When
            val result = change()

            // Then
            assertIs<Result.Failure>(result, name)
            assertEquals(ApplicationError.NotFound, result.error, name)
        }
    }

    @Test
    fun testAnAnswerThatIsNotJsonIsUnexpected() = runTest {
        // Given
        body = "<html>Bad Gateway</html>"

        for ((name, change) in boxChanges) {
            // When
            val result = change()

            // Then
            assertEquals(Result.Failure(ApplicationError.Unexpected("Unexpected server response")), result, name)
        }
    }

    @Test
    fun testABoxOfAKindThisAppDoesNotKnowIsUnexpected() = runTest {
        // Given: a box kind from a newer server
        body = """{"id":"box-1","name":"Magazine File","kind":"MAGAZINE_FILE","entryCount":0,"createdAtEpochMillis":0}"""

        for ((name, change) in boxChanges) {
            // When
            val result = change()

            // Then
            assertEquals(Result.Failure(ApplicationError.Unexpected("invalid container kind: MAGAZINE_FILE")), result, name)
        }
    }

    @Test
    fun testAMovedEntryTheAppCannotReadIsUnexpected() = runTest {
        // Given
        body = """{"unexpected":true}"""

        // When
        val result = repo.moveComicBookCollectionEntryToContainer(entry, box)

        // Then: a failure to show, as for every other box change, not a crash
        assertEquals(Result.Failure(ApplicationError.Unexpected("Unexpected server response")), result)
    }

    @Test
    fun testAnEntryTakenOutOfItsBoxIsBackInTheStack() = runTest {
        // Given
        status = HttpStatusCode.NoContent

        // When
        val result = repo.removeComicBookCollectionEntryFromContainer(entry)

        // Then
        val taken = assertIs<Result.Success<com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry>>(result).value
        assertEquals(entry, taken.id)
        assertEquals(null, taken.containerId)
    }

    @Test
    fun testAChangeMadeBeforeTheContainersWereEverFetchedStillReachesTheServer() = runTest {
        // Given: nothing on the device yet
        body = """{"id":"box-1","name":"Long Box 2","kind":"LONG_BOX","entryCount":0,"createdAtEpochMillis":0}"""

        for ((name, change) in boxChanges.drop(1) + everyChange.filter { it.first in setOf("reorder", "delete") }) {
            // When / Then
            assertIs<Result.Success<*>>(change(), name)
        }
    }

    @Test
    fun testAnEntryInAStateThisAppDoesNotKnowIsUnexpected() = runTest {
        // Given: from a newer server
        body = """{"id":"entry-1","scannedCode":"759606095582","status":"GRADED","addedAtEpochMillis":0}"""

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("invalid entry response")), repo.moveComicBookCollectionEntryToContainer(entry, box))
    }

    @Test
    fun testAFailedFetchSaysWhy() = runTest {
        // Given
        status = HttpStatusCode.InternalServerError
        body = """{"code":"internal","message":"Something went wrong"}"""

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("Something went wrong")), repo.refreshContainers())

        // When / Then: busy, with how long to wait if it said
        status = HttpStatusCode.TooManyRequests
        body = """{"code":"rate_limited","message":"Busy","retryAfterSeconds":60}"""
        assertEquals(Result.Failure(ApplicationError.RateLimited(60)), repo.refreshContainers())
        body = ""
        assertEquals(Result.Failure(ApplicationError.RateLimited(null)), repo.refreshContainers())
    }
}
