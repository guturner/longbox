package com.guturner.longbox.server.collecting.rest

import com.guturner.longbox.contract.collecting.dtos.CatalogLookupRequest
import com.guturner.longbox.contract.collecting.dtos.CollectionResponse
import com.guturner.longbox.contract.collecting.dtos.ComicBookAliasDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookCollectionEntryDto
import com.guturner.longbox.contract.collecting.dtos.ComicBookDto
import com.guturner.longbox.contract.collecting.dtos.LinkEntryRequest
import com.guturner.longbox.contract.collecting.dtos.ReleasesResponse
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorDto
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.usecases.EnrichComicBooksUseCase
import com.guturner.longbox.domain.collecting.usecases.FindStoryArcUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookBarcodeError
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.scanning.usecases.ResolveBarcodeUseCase
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.MockComicBookBarcodeRepository
import com.guturner.longbox.server.MockComicBookCatalogRepository
import com.guturner.longbox.server.MockComicBookCollectionStore
import com.guturner.longbox.server.MockIssueDetailsRepository
import com.guturner.longbox.server.RecordingEventPublisher
import com.guturner.longbox.server.StoryArcCatalogOf
import com.guturner.longbox.server.TestSessions
import com.guturner.longbox.server.TestSessions.Companion.FRIEND_GOOGLE_TOKEN
import com.guturner.longbox.server.collecting.services.ComicBookCollectionService
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.jsonClient
import com.guturner.longbox.server.longboxApi
import com.guturner.longbox.server.scanning.consumers.ScanComicBookConsumer
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComicBookCollectionRoutesTest {

    private val sessions = TestSessions()
    private val store = MockComicBookCollectionStore()
    private val catalog = MockComicBookCatalogRepository()
    private val events = RecordingEventPublisher()
    private val consumer = ScanComicBookConsumer(store, ResolveBarcodeUseCase(MockComicBookBarcodeRepository()), events)
    private val collection = ComicBookCollectionService(store, consumer, events, catalog = catalog)
    private val comicVine = MockIssueDetailsRepository(IntegrationId.COMICVINE)
    private val metron = MockIssueDetailsRepository(IntegrationId.METRON, catalogsOwn = true)
    private val enrich = EnrichComicBooksUseCase(listOf(comicVine, metron), listOf(comicVine, metron))
    private val comicVineArcs = MockComicBookCatalogRepository()

    private fun ApplicationTestBuilder.api() = longboxApi(sessions.tokens) {
        val arcCatalogs = listOf(StoryArcCatalogOf(catalog), StoryArcCatalogOf(comicVineArcs, source = IntegrationId.COMICVINE))
        comicBookCollectionRoutes(collection, catalog, enrich, FindStoryArcUseCase(arcCatalogs))
    }

    private suspend fun ApplicationTestBuilder.signedIn(googleToken: String = TestSessions.OWNER_GOOGLE_TOKEN): HttpClient =
        jsonClient(sessions.signIn(googleToken).tokens.accessToken)

    private suspend fun HttpClient.scan(
        code: String = "759606095582",
        addOn: String? = "00111",
    ) = post("$API_V1/collection/scans") { jsonBody(ScanRequest(code, addOn)) }

    @Test
    fun testCollectionRequiresSignIn() = testApplication {
        // Given
        api()

        // When
        val response = jsonClient().get("$API_V1/collection")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testScanIsAcceptedAsPending() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When
        val response = client.scan()

        // Then: 202 — accepted, to be looked up in the background
        assertEquals(HttpStatusCode.Accepted, response.status)
        val entry = response.body<ComicBookCollectionEntryDto>()
        assertEquals("75960609558200111", entry.scannedBarcode)
        assertEquals("PENDING", entry.state)
    }

    @Test
    fun testInvalidBarcodeIsUnprocessable() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When
        val response = client.scan(code = "759606095583")

        // Then: the reason is safe to show the user
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(ApplicationErrorDto("invalid_barcode", ComicBookBarcodeError.INVALID_CHECK_DIGIT.message), response.body<ApplicationErrorDto>())
    }

    @Test
    fun testMalformedScanBodyIsBadRequest() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When
        val response = client.post("$API_V1/collection/scans") {
            contentType(ContentType.Application.Json)
            setBody("""{"addOn": "00111"}""")
        }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("bad_request", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testDailyScanLimitIsTooManyRequests() = testApplication {
        // Given
        api()
        val client = signedIn()
        store.scansToday = 2_000

        // When
        val response = client.scan()

        // Then: the app is told when to try again
        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        assertEquals(3_600L, response.body<ApplicationErrorDto>().retryAfterSeconds)
    }

    @Test
    fun testCollectionListsOnlyYourComics() = testApplication {
        // Given
        api()
        val owner = signedIn()
        val friend = signedIn(FRIEND_GOOGLE_TOKEN)
        owner.scan(addOn = "00111")
        friend.scan(addOn = "00211")

        // When
        val response = owner.get("$API_V1/collection")

        // Then
        assertEquals(listOf("75960609558200111"), response.body<CollectionResponse>().entries.map { it.scannedBarcode })
    }

    @Test
    fun testRemoveComic() = testApplication {
        // Given
        api()
        val client = signedIn()
        val entry = client.scan().body<ComicBookCollectionEntryDto>()

        // When
        val first = client.delete("$API_V1/collection/${entry.id}")
        val second = client.delete("$API_V1/collection/${entry.id}")

        // Then
        assertEquals(HttpStatusCode.NoContent, first.status)
        assertEquals(HttpStatusCode.NotFound, second.status)
    }

    /** Scans a comic and has the catalog fail to match it, as a typo in Metron's barcode would (FIX-93). */
    private suspend fun HttpClient.failedScan(): ComicBookCollectionEntryDto {
        val entry = scan().body<ComicBookCollectionEntryDto>()
        val id = UUID.fromString(entry.id)
        store.rows[id] = store.rows.getValue(id).copy(state = ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED)
        return entry
    }

    /** A scan the catalog matched to [comicId]. */
    private suspend fun HttpClient.copyOf(comicId: Long): ComicBookCollectionEntryDto {
        val entry = scan().body<ComicBookCollectionEntryDto>()
        val id = UUID.fromString(entry.id)
        store.rows[id] = store.rows.getValue(id).copy(state = ComicBookCollectionEntryLifecycleState.IN_STACK, comicBook = Fixtures.comicBook(comicId))
        return entry
    }

    @Test
    fun testSaveAnAliasAndItComesWithTheCollection() = testApplication {
        // Given
        api()
        val client = signedIn()
        client.copyOf(42)

        // When
        val response = client.put("$API_V1/collection/comics/42/alias") { jsonBody(ComicBookAliasDto(" Detective ", "0.5")) }

        // Then: saved trimmed, and on the copy as the collection lists it (FEAT-48)
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(ComicBookAliasDto("Detective", "0.5"), response.body<ComicBookAliasDto>())
        val listed = client.get("$API_V1/collection").body<CollectionResponse>().entries.single()
        assertEquals(ComicBookAliasDto("Detective", "0.5"), listed.alias)
    }

    @Test
    fun testTakeAnAliasOff() = testApplication {
        // Given
        api()
        val client = signedIn()
        client.copyOf(42)
        client.put("$API_V1/collection/comics/42/alias") { jsonBody(ComicBookAliasDto("Detective")) }

        // When
        val response = client.put("$API_V1/collection/comics/42/alias") { jsonBody(ComicBookAliasDto()) }

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(null, client.get("$API_V1/collection").body<CollectionResponse>().entries.single().alias)
    }

    @Test
    fun testAnAliasTooLongIsABadRequest() = testApplication {
        // Given
        api()
        val client = signedIn()
        client.copyOf(42)

        // When
        val response = client.put("$API_V1/collection/comics/42/alias") { jsonBody(ComicBookAliasDto("x".repeat(101))) }

        // Then
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun testCantAliasAComicOnlyAnotherUserHas() = testApplication {
        // Given: the friend has issue 42; the owner doesn't
        api()
        signedIn(FRIEND_GOOGLE_TOKEN).copyOf(42)
        val owner = signedIn()

        // When
        val response = owner.put("$API_V1/collection/comics/42/alias") { jsonBody(ComicBookAliasDto("Detective")) }

        // Then: as if it weren't there, and the friend's copy keeps no alias
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTrue(store.aliases.isEmpty())
    }

    @Test
    fun testLinkAFailedScanByHand() = testApplication {
        // Given
        api()
        val client = signedIn()
        catalog.comicBooks += Fixtures.comicBook(42)
        val entry = client.failedScan()

        // When
        val response = client.put("$API_V1/collection/${entry.id}/link") { jsonBody(LinkEntryRequest(comicId = 42)) }

        // Then: marked as linked by hand, with the barcode as scanned
        assertEquals(HttpStatusCode.OK, response.status)
        val linked = response.body<ComicBookCollectionEntryDto>()
        assertTrue(linked.linkedByHand)
        assertEquals(entry.scannedBarcode, linked.scannedBarcode)
    }

    @Test
    fun testUnlinkAScanLinkedByHand() = testApplication {
        // Given
        api()
        val client = signedIn()
        catalog.comicBooks += Fixtures.comicBook(42)
        val entry = client.failedScan()
        client.put("$API_V1/collection/${entry.id}/link") { jsonBody(LinkEntryRequest(comicId = 42)) }

        // When
        val response = client.delete("$API_V1/collection/${entry.id}/link")

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertFalse(response.body<ComicBookCollectionEntryDto>().linkedByHand)
    }

    @Test
    fun testCannotLinkAnotherUsersComic() = testApplication {
        // Given
        api()
        catalog.comicBooks += Fixtures.comicBook(42)
        val friendsEntry = signedIn(FRIEND_GOOGLE_TOKEN).failedScan()
        val owner = signedIn()

        // When
        val linked = owner.put("$API_V1/collection/${friendsEntry.id}/link") { jsonBody(LinkEntryRequest(comicId = 42)) }
        val unlinked = owner.delete("$API_V1/collection/${friendsEntry.id}/link")

        // Then
        assertEquals(HttpStatusCode.NotFound, linked.status)
        assertEquals(HttpStatusCode.NotFound, unlinked.status)
        assertTrue(store.barcodeLinks.isEmpty())
    }

    @Test
    fun testCannotRemoveAnotherUsersComic() = testApplication {
        // Given
        api()
        val owner = signedIn()
        val friend = signedIn(FRIEND_GOOGLE_TOKEN)
        val friendsEntry = friend.scan().body<ComicBookCollectionEntryDto>()

        // When
        val response = owner.delete("$API_V1/collection/${friendsEntry.id}")

        // Then
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(1, friend.get("$API_V1/collection").body<CollectionResponse>().entries.size)
    }

    @Test
    fun testComicDetail() = testApplication {
        // Given
        api()
        catalog.comicBooks += Fixtures.comicBook(42)

        // When
        val response = signedIn().get("$API_V1/comics/42")

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(42L, response.body<ComicBookDto>().id)
    }

    @Test
    fun testUnknownOrNonNumericComicIdIsNotFound() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When / Then
        assertEquals(HttpStatusCode.NotFound, client.get("$API_V1/comics/404").status)
        assertEquals(HttpStatusCode.NotFound, client.get("$API_V1/comics/batman").status)
    }

    @Test
    fun testCreatorAndStoryArcDetail() = testApplication {
        // Given
        api()
        catalog.creators += ComicBookCreator(ComicBookCreatorId(4), "Scott Snyder", null, null, null, null)
        catalog.storyArcs += StoryArc(StoryArcId(6), "The Zoo", null, null)
        val client = signedIn()

        // When
        val creator = client.get("$API_V1/creators/4")
        val arc = client.get("$API_V1/arcs/6")

        // Then
        assertEquals("Scott Snyder", creator.body<ComicBookCreatorDto>().name)
        assertEquals("The Zoo", arc.body<StoryArcDto>().name)
    }

    @Test
    fun testCatalogOfflineIsBadGateway() = testApplication {
        // Given: Metron is unreachable from the server
        api()
        catalog.error = ApplicationError.Offline

        // When
        val response = signedIn().get("$API_V1/comics/42")

        // Then
        assertEquals(HttpStatusCode.BadGateway, response.status)
        assertEquals("upstream_unavailable", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testUnexpectedErrorsDoNotLeakDetails() = testApplication {
        // Given: an internal error carrying detail no client should see
        api()
        catalog.error = ApplicationError.Unexpected("SQLException at jdbc:postgresql://db:5432/longbox")

        // When
        val response = signedIn().get("$API_V1/comics/42")

        // Then
        assertEquals(HttpStatusCode.BadGateway, response.status)
        assertEquals(ApplicationErrorDto("upstream_error", "Catalog error"), response.body<ApplicationErrorDto>())
        assertFalse("postgresql" in response.bodyAsText())
    }

    @Test
    fun testReleasesForAWeek() = testApplication {
        // Given
        api()
        catalog.releases = listOf(Fixtures.comicBook(1), Fixtures.comicBook(2))

        // When
        val response = signedIn().get("$API_V1/releases?from=2024-10-06&to=2024-10-12")

        // Then
        val releases = response.body<ReleasesResponse>()
        assertEquals("2024-10-06", releases.from)
        assertEquals("2024-10-12", releases.to)
        assertEquals(listOf(1L, 2L), releases.comics.map { it.id })
        assertEquals(listOf(CalendarDate(2024, 10, 6) to CalendarDate(2024, 10, 12)), catalog.requestedRanges)
        assertEquals(listOf(emptySet<String>()), catalog.requestedPublishers) // no publishers: the catalog's defaults
    }

    @Test
    fun testReleasesForChosenPublishers() = testApplication {
        // Given
        api()

        // When
        val response = signedIn().get("$API_V1/releases?from=2024-10-06&to=2024-10-12&publisher=Image&publisher=%20Oni%20Press%20&publisher=Image&publisher=")

        // Then: trimmed, deduplicated, blanks dropped
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf(setOf("Image", "Oni Press")), catalog.requestedPublishers)
    }

    @Test
    fun testReleasesRejectTooManyOrOverlongPublishers() = testApplication {
        // Given
        api()
        val client = signedIn()
        val week = "$API_V1/releases?from=2024-10-06&to=2024-10-12"

        // When
        val tooMany = client.get(week + (1..21).joinToString("") { "&publisher=P$it" })
        val overlong = client.get("$week&publisher=" + "x".repeat(101))
        val twenty = client.get(week + (1..20).joinToString("") { "&publisher=P$it" })

        // Then
        assertEquals(HttpStatusCode.BadRequest, tooMany.status)
        assertEquals(HttpStatusCode.BadRequest, overlong.status)
        assertEquals(HttpStatusCode.OK, twenty.status)
        assertEquals(1, catalog.requestedPublishers.size)
    }

    @Test
    fun testReleasesAllowUpToTwoWeeks() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When / Then: 13 days apart is fine, 14 is one day too many
        assertEquals(HttpStatusCode.OK, client.get("$API_V1/releases?from=2024-10-06&to=2024-10-19").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/releases?from=2024-10-06&to=2024-10-20").status)
    }

    @Test
    fun testReleasesRejectBadRanges() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When / Then: missing, unreadable, or backwards dates never reach Metron
        for (query in listOf("", "?from=2024-10-06", "?from=next-week&to=2024-10-12", "?from=2024-10-12&to=2024-10-06")) {
            assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/releases$query").status, "\"$query\"")
        }
        assertTrue(catalog.requestedRanges.isEmpty())
    }

    @Test
    fun testCatalogRateLimitIsPassedOn() = testApplication {
        // Given
        api()
        catalog.error = ApplicationError.RateLimited(retryAfterSeconds = 120)

        // When
        val response = signedIn().get("$API_V1/releases?from=2024-10-06&to=2024-10-12")

        // Then
        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        assertEquals(120L, response.body<ApplicationErrorDto>().retryAfterSeconds)
    }

    @Test
    fun testComicDetailTakesComicVinesSummaryAndArcs() = testApplication {
        // Given: ComicVine knows issue 42's summary and arcs (FEAT-45)
        api()
        catalog.comicBooks += Fixtures.comicBook(42)
        val arc = StoryArcRef(StoryArcId(61292, IntegrationId.COMICVINE), "DC K.O.")
        comicVine.lookups[ComicBookId(42)] = IssueDetails("Heroes fight Darkseid.", listOf(arc))

        // When
        val comic = signedIn().get("$API_V1/comics/42").body<ComicBookDto>()

        // Then: the arc says which catalog it's from
        assertEquals("Heroes fight Darkseid.", comic.summary)
        assertEquals(listOf(StoryArcRefDto(61292, "DC K.O.", source = "comicvine")), comic.storyArcs)
    }

    @Test
    fun testComicDetailFallsBackToMetronWhenComicVineHasNothing() = testApplication {
        // Given
        api()
        catalog.comicBooks += Fixtures.comicBook(42).copy(summary = "Metron's summary.")

        // When
        val comic = signedIn().get("$API_V1/comics/42").body<ComicBookDto>()

        // Then
        assertEquals("Metron's summary.", comic.summary)
        assertEquals(listOf(ComicBookId(42)), comicVine.lookedUp)
    }

    @Test
    fun testStoryArcFromComicVine() = testApplication {
        // Given
        api()
        comicVineArcs.storyArcs += StoryArc(StoryArcId(6, IntegrationId.COMICVINE), "Court of Owls", null, null)
        catalog.storyArcs += StoryArc(StoryArcId(6), "The Zoo", null, null)
        val client = signedIn()

        // When
        val fromComicVine = client.get("$API_V1/arcs/6?source=comicvine").body<StoryArcDto>()
        val fromMetron = client.get("$API_V1/arcs/6").body<StoryArcDto>()

        // Then: the same number, two different arcs
        assertEquals(StoryArcDto(6, "Court of Owls", source = "comicvine"), fromComicVine)
        assertEquals(StoryArcDto(6, "The Zoo"), fromMetron)
    }

    @Test
    fun testStoryArcFromAnUnknownSourceIsNotFound() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When / Then
        assertEquals(HttpStatusCode.NotFound, client.get("$API_V1/arcs/6?source=marvel").status)
        assertEquals(HttpStatusCode.NotFound, client.get("$API_V1/arcs/6?source=Not%20A%20Name").status)
    }

    @Test
    fun testIdsThatArentIdsAreNotFound() = testApplication {
        // Given: the routes parse ids, so the service never sees one that can't exist
        api()
        val client = signedIn()

        // When
        val responses = listOf(
            client.delete("$API_V1/collection/not-a-uuid"),
            client.put("$API_V1/collection/not-a-uuid/link") { jsonBody(LinkEntryRequest(42)) },
            client.delete("$API_V1/collection/nope/link"),
            client.put("$API_V1/collection/comics/not-a-number/alias") { jsonBody(ComicBookAliasDto("Detective")) },
        )

        // Then
        responses.forEach { assertEquals(HttpStatusCode.NotFound, it.status, it.call.request.url.encodedPath) }
        assertTrue(events.recorded.isEmpty())
    }

    @Test
    fun testAScanForAContainerIdThatIsntOneIsStillAdded() = testApplication {
        // Given
        api()
        val client = signedIn()

        // When
        val response = client.post("$API_V1/collection/scans") { jsonBody(ScanRequest("759606095582", "00111", targetContainerId = "not-a-uuid")) }

        // Then: best effort, the scan lands unsorted rather than being lost
        assertEquals(HttpStatusCode.Accepted, response.status)
        assertNull(response.body<ComicBookCollectionEntryDto>().containerId)
    }

    @Test
    fun testALookupIsPausedResumedAndStoppedByItsOwnerOnly() = testApplication {
        // Given (FEAT-52)
        api()
        val owner = signedIn()
        val friend = signedIn(FRIEND_GOOGLE_TOKEN)
        val id = owner.scan().body<ComicBookCollectionEntryDto>().id
        suspend fun HttpClient.control(
            action: String,
            entryId: String = id,
        ) = put("$API_V1/collection/$entryId/lookup") { jsonBody(CatalogLookupRequest(action)) }

        // When / Then
        assertEquals(HttpStatusCode.NotFound, friend.control("PAUSE").status)
        assertTrue(owner.control("PAUSE").body<ComicBookCollectionEntryDto>().lookupPaused)
        assertFalse(owner.control("RESUME").body<ComicBookCollectionEntryDto>().lookupPaused)
        assertEquals("LOOKUP_FAILED", owner.control("STOP").body<ComicBookCollectionEntryDto>().state)

        // Then: once it's over there's nothing to pause, and nonsense is refused
        assertFalse(owner.control("PAUSE").body<ComicBookCollectionEntryDto>().lookupPaused)
        assertEquals(HttpStatusCode.BadRequest, owner.control("EXPLODE").status)
        assertEquals(HttpStatusCode.NotFound, owner.control("PAUSE", entryId = "not-an-id").status)
    }
}
