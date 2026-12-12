package com.guturner.longbox.server.collecting.clients.comicvine.entities

import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.MockCrossReferences
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineClient
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineLimits
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineSamples
import com.guturner.longbox.server.common.ComicVineConfig
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.RateLimiter
import com.guturner.longbox.server.rowCount
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [CachedComicVineCatalog] with its cache tables in a real, migrated Postgres and ComicVine on a MockEngine. */
class CachedComicVineCatalogTest {

    private lateinit var db: Database
    private var now = Instant.parse("2026-12-12T12:00:00Z")
    private val paths = mutableListOf<String>()
    private var status: HttpStatusCode = HttpStatusCode.OK
    private var body: (String) -> String = { path -> if (path.startsWith("/api/story_arc/")) ComicVineSamples.STORY_ARC else ComicVineSamples.ISSUE }
    private val crossReferences = MockCrossReferences()

    private val comic = Fixtures.comicBook(153866)
    private val dcKo = StoryArcRef(StoryArcId(61292, IntegrationId.COMICVINE), "\"Justice League\" DC K.O.")

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
        crossReferences.issues[comic.id to IntegrationId.COMICVINE] = 1137136
    }

    private fun catalog() = CachedComicVineCatalog(
        db,
        ComicVineClient(
            ComicVineConfig("key", "Longbox/1.0 (test)"),
            ComicVineLimits(),
            http = HttpClient(
                MockEngine { request ->
                    paths += request.url.encodedPath
                    respond(body(request.url.encodedPath), status, headersOf(HttpHeaders.ContentType, "application/json"))
                },
            ) { expectSuccess = false },
            pace = RateLimiter(listOf(RateLimiter.Window(1, Int.MAX_VALUE, waits = true))),
        ),
        crossReferences,
        now = { now },
    )

    @Test
    fun testLooksAnIssueUpOnceThenRemembersIt() = runTest {
        // Given
        val catalog = catalog()

        // When
        val first = catalog.findIssueDetails(comic)
        val second = catalog.findIssueDetails(comic)

        // Then
        val details = (first as Result.Success).value
        assertEquals(listOf(dcKo), details.storyArcs)
        assertTrue(details.summary!!.startsWith("DC'S MAJOR 2025 EVENT IS HERE!"))
        assertEquals(first, second)
        assertEquals(listOf("/api/issue/4000-1137136/"), paths)
    }

    @Test
    fun testListsReadOnlyTheCache() = runTest {
        // Given
        val catalog = catalog()
        val other = Fixtures.comicBook(2)
        catalog.findIssueDetails(comic)
        paths.clear()

        // When
        val known = catalog.cachedIssueDetails(listOf(comic, other))

        // Then: no request, and the comic never looked up isn't in the answer
        assertEquals(setOf(comic.id), known.keys)
        assertEquals(listOf(dcKo), known.getValue(comic.id).storyArcs)
        assertTrue(paths.isEmpty())
        assertEquals(emptyMap(), catalog.cachedIssueDetails(emptyList()))
    }

    @Test
    fun testAnIssueComicVineDoesntKnowIsRememberedAsNothing() = runTest {
        // Given: Metron records no ComicVine id for the issue
        crossReferences.issues.clear()
        val catalog = catalog()

        // When
        val details = catalog.findIssueDetails(comic)

        // Then: nothing is asked of ComicVine, and the answer is kept
        assertEquals(Result.Success(IssueDetails.NONE), details)
        assertTrue(paths.isEmpty())
        assertEquals(mapOf(comic.id to IssueDetails.NONE), catalog.cachedIssueDetails(listOf(comic)))
    }

    @Test
    fun testAnIssueComicVineCantFindIsNothing() = runTest {
        // Given
        status = HttpStatusCode.NotFound
        body = { ComicVineSamples.NOT_FOUND }

        // When / Then
        assertEquals(Result.Success(IssueDetails.NONE), catalog().findIssueDetails(comic))
    }

    @Test
    fun testDetailsExpire() = runTest {
        // Given: one comic from 2020, one with no date (so treated as new), and one ComicVine knows nothing about
        val old = Fixtures.comicBook(1).copy(storeDate = CalendarDate.parse("2020-01-01"))
        crossReferences.issues[old.id to IntegrationId.COMICVINE] = 1137136
        val unknown = Fixtures.comicBook(3)
        val catalog = catalog()
        listOf(old, comic, unknown).forEach { catalog.findIssueDetails(it) }

        // When / Then
        now = now.plus(Duration.ofDays(8))
        assertEquals(setOf(old.id, unknown.id), catalog.cachedIssueDetails(listOf(old, comic, unknown)).keys, "a new issue is looked up again after a week")
        now = now.plus(Duration.ofDays(7))
        assertEquals(setOf(old.id), catalog.cachedIssueDetails(listOf(old, comic, unknown)).keys, "nothing found is checked again after two weeks")
        now = now.plus(Duration.ofDays(90))
        assertEquals(emptySet(), catalog.cachedIssueDetails(listOf(old, comic, unknown)).keys)
    }

    @Test
    fun testAnExpiredIssueIsLookedUpAgain() = runTest {
        // Given
        val catalog = catalog()
        catalog.findIssueDetails(comic)
        now = now.plus(Duration.ofDays(8))

        // When
        catalog.findIssueDetails(comic)

        // Then
        assertEquals(2, paths.size)
        assertEquals(1, db.rowCount("integration_issue_details"))
    }

    @Test
    fun testStaleDetailsBeatNoneWhenComicVineFails() = runTest {
        // Given
        val catalog = catalog()
        val fresh = catalog.findIssueDetails(comic)
        now = now.plus(Duration.ofDays(8))
        status = HttpStatusCode.BadGateway
        body = { "<html>502</html>" }

        // When / Then
        assertEquals(fresh, catalog.findIssueDetails(comic))
    }

    @Test
    fun testAFailureWithNothingCachedIsAFailure() = runTest {
        // Given
        status = HttpStatusCode.BadGateway
        body = { "<html>502</html>" }

        // When / Then
        assertEquals(Result.Failure(ApplicationError.Unexpected("ComicVine HTTP 502")), catalog().findIssueDetails(comic))
    }

    @Test
    fun testACrossReferenceFailureFallsBackToTheCache() = runTest {
        // Given
        val catalog = catalog()
        val fresh = catalog.findIssueDetails(comic)
        now = now.plus(Duration.ofDays(8))
        crossReferences.failure = ApplicationError.Offline

        // When / Then
        assertEquals(fresh, catalog.findIssueDetails(comic))
        assertEquals(Result.Failure(ApplicationError.Offline), catalog.findIssueDetails(Fixtures.comicBook(9)))
    }

    @Test
    fun testFindsAStoryArcAndRemembersIt() = runTest {
        // Given
        val catalog = catalog()

        // When
        val first = catalog.findStoryArcById(dcKo.id)
        val second = catalog.findStoryArcById(dcKo.id)

        // Then
        val arc = (first as Result.Success).value
        assertEquals("\"Justice League\" DC K.O.", arc.name)
        assertEquals(dcKo.id, arc.id)
        assertEquals(first, second)
        assertEquals(listOf("/api/story_arc/4045-61292/"), paths)
    }

    @Test
    fun testAStaleArcBeatsNoneWhenComicVineFails() = runTest {
        // Given
        val catalog = catalog()
        val fresh = catalog.findStoryArcById(dcKo.id)
        now = now.plus(Duration.ofDays(31))
        status = HttpStatusCode.BadGateway
        body = { "<html>502</html>" }

        // When / Then
        assertEquals(fresh, catalog.findStoryArcById(dcKo.id))
        assertEquals(Result.Failure(ApplicationError.Unexpected("ComicVine HTTP 502")), catalog.findStoryArcById(StoryArcId(1, IntegrationId.COMICVINE)))
    }

    @Test
    fun testArcsFromOtherCatalogsOrMissingAreNotFound() = runTest {
        // Given
        val catalog = catalog()

        // When / Then
        assertEquals(Result.Failure(ApplicationError.NotFound), catalog.findStoryArcById(StoryArcId(61292)))
        status = HttpStatusCode.NotFound
        body = { ComicVineSamples.NOT_FOUND }
        assertEquals(Result.Failure(ApplicationError.NotFound), catalog.findStoryArcById(StoryArcId(5, IntegrationId.COMICVINE)))
    }

    @Test
    fun testSearchesArcsAndRemembersTheAnswer() = runTest {
        // Given
        body = { ComicVineSamples.SEARCH }
        val catalog = catalog()

        // When
        val first = catalog.searchStoryArcs("Owls")
        val second = catalog.searchStoryArcs(" owls ")

        // Then: by name, nameless results dropped, one request
        val courtOfOwls = StoryArcRef(StoryArcId(56683, IntegrationId.COMICVINE), "\"Batman\" A Court of Owls")
        val nightOfTheOwls = StoryArcRef(StoryArcId(56675, IntegrationId.COMICVINE), "\"Batman\" The Night of the Owls")
        assertEquals(Result.Success(listOf(courtOfOwls, nightOfTheOwls)), first)
        assertEquals(first, second)
        assertEquals(1, paths.size)
    }

    @Test
    fun testShortOrFailedSearches() = runTest {
        // Given
        val catalog = catalog()

        // When / Then
        assertEquals(Result.Success(emptyList()), catalog.searchStoryArcs("x"))
        assertTrue(paths.isEmpty())
        body = { ComicVineSamples.BAD_KEY }
        assertEquals(Result.Failure(ApplicationError.Unauthorized), catalog.searchStoryArcs("owls"))
    }
}
