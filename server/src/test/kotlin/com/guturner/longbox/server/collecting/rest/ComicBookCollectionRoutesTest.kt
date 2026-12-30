package com.guturner.longbox.server.collecting.rest

import com.guturner.longbox.contract.collecting.dtos.AddComicBookRequest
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
import com.guturner.longbox.contract.sorting.dtos.MoveComicBookCollectionEntryToContainerRequest
import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import com.guturner.longbox.domain.common.ComicBookBarcodeError
import com.guturner.longbox.domain.pulling.constants.NEW_RELEASE_PUBLISHERS
import com.guturner.longbox.server.ABSOLUTE_BATMAN_1
import com.guturner.longbox.server.FakeComicVine
import com.guturner.longbox.server.FakeMetron
import com.guturner.longbox.server.ServerUnderTest
import com.guturner.longbox.server.StandIns
import com.guturner.longbox.server.StandIns.Companion.FRIEND_GOOGLE_TOKEN
import com.guturner.longbox.server.UNHURRIED
import com.guturner.longbox.server.common.ComicVineConfig
import com.guturner.longbox.server.common.IntegrationsConfig
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.givenContainer
import com.guturner.longbox.server.jsonBody
import com.guturner.longbox.server.library
import com.guturner.longbox.server.libraryOnceLookedUp
import com.guturner.longbox.server.longboxServer
import com.guturner.longbox.server.scan
import com.guturner.longbox.server.userId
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
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComicBookCollectionRoutesTest {

    private val absoluteBatman = FakeMetron.Issue(42, ABSOLUTE_BATMAN_1, "Absolute Batman", "1", arcs = listOf(FakeMetron.Arc(6, "The Zoo")))

    /** ComicVine does summaries and arcs, with Metron to fall back on (FEAT-45). */
    private fun longboxWithComicVine(test: suspend ServerUnderTest.() -> Unit) = longboxServer(
        configure = { config ->
            config.copy(
                comicVine = ComicVineConfig(apiKey = "key", userAgent = "Longbox/test"),
                integrations = IntegrationsConfig.parse(
                    "capabilities: { storyArcs: [comicvine, metron], issueSummaries: [comicvine, metron] }",
                ).copy(providers = UNHURRIED),
            )
        },
        test = test,
    )

    @Test
    fun testCollectionRequiresSignIn() = longboxServer {
        // When
        val response = jsonClient().get("$API_V1/collection")

        // Then
        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun testScanIsAcceptedAsPending() = longboxServer {
        // Given: Metron is slower than the answer
        metron.hold = CompletableDeferred()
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
    fun testInvalidBarcodeIsUnprocessable() = longboxServer {
        // Given
        val client = signedIn()

        // When
        val response = client.scan("759606095583")

        // Then: the reason is safe to show the user
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(ApplicationErrorDto("invalid_barcode", ComicBookBarcodeError.INVALID_CHECK_DIGIT.message), response.body<ApplicationErrorDto>())
    }

    @Test
    fun testMalformedScanBodyIsBadRequest() = longboxServer {
        // Given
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
    fun testDailyScanLimitIsTooManyRequests() = longboxServer {
        // Given: two thousand scans today already
        val client = signedIn()
        val owner = db.userId(StandIns.OWNER_EMAIL)
        db.transaction {
            prepare(
                """
                insert into collection_entry (id, user_id, scanned_code, status)
                select gen_random_uuid(), ?, lpad(n::text, 12, '0'), 'IN_STACK' from generate_series(1, 2000) n
                """.trimIndent(),
                owner,
            ).update()
        }

        // When
        val response = client.scan()

        // Then: the app is told when to try again
        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        assertEquals(3_600L, response.body<ApplicationErrorDto>().retryAfterSeconds)
    }

    @Test
    fun testCollectionListsOnlyYourComics() = longboxServer {
        // Given
        val owner = signedIn()
        val friend = signedIn(FRIEND_GOOGLE_TOKEN)
        owner.scan("75960609558200111")
        friend.scan("75960609558200211")

        // When
        val response = owner.get("$API_V1/collection")

        // Then
        assertEquals(listOf("75960609558200111"), response.body<CollectionResponse>().entries.map { it.scannedBarcode })
    }

    @Test
    fun testRemoveComic() = longboxServer {
        // Given
        val client = signedIn()
        val entry = client.scan().body<ComicBookCollectionEntryDto>()

        // When
        val first = client.delete("$API_V1/collection/${entry.id}")
        val second = client.delete("$API_V1/collection/${entry.id}")

        // Then
        assertEquals(HttpStatusCode.NoContent, first.status)
        assertEquals(HttpStatusCode.NotFound, second.status)
    }

    /** A scan of a comic Metron has under another barcode, as a typo in its data would leave it (FIX-93). */
    private suspend fun HttpClient.failedScan(): ComicBookCollectionEntryDto {
        scan(MISTYPED_IN_METRON)
        return libraryOnceLookedUp().single().also { assertEquals("LOOKUP_FAILED", it.state) }
    }

    @Test
    fun testSaveAnAliasAndItComesWithTheCollection() = longboxServer {
        // Given
        val client = signedIn()
        metron.issues += absoluteBatman
        client.scan()
        client.libraryOnceLookedUp()

        // When
        val response = client.put("$API_V1/collection/comics/42/alias") { jsonBody(ComicBookAliasDto(" Detective ", "0.5")) }

        // Then: saved trimmed, and on the copy as the collection lists it (FEAT-48)
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(ComicBookAliasDto("Detective", "0.5"), response.body<ComicBookAliasDto>())
        val listed = client.get("$API_V1/collection").body<CollectionResponse>().entries.single()
        assertEquals(ComicBookAliasDto("Detective", "0.5"), listed.alias)
    }

    @Test
    fun testLinkAFailedScanByHand() = longboxServer {
        // Given
        val client = signedIn()
        metron.issues += absoluteBatman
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
    fun testUnlinkAScanLinkedByHand() = longboxServer {
        // Given
        val client = signedIn()
        metron.issues += absoluteBatman
        val entry = client.failedScan()
        client.put("$API_V1/collection/${entry.id}/link") { jsonBody(LinkEntryRequest(comicId = 42)) }

        // When
        val response = client.delete("$API_V1/collection/${entry.id}/link")

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertFalse(response.body<ComicBookCollectionEntryDto>().linkedByHand)
    }

    @Test
    fun testComicDetail() = longboxServer {
        // Given
        metron.issues += absoluteBatman

        // When
        val response = signedIn().get("$API_V1/comics/42")

        // Then
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(42L, response.body<ComicBookDto>().id)
    }

    @Test
    fun testUnknownOrNonNumericComicIdIsNotFound() = longboxServer {
        // Given
        val client = signedIn()

        // When / Then
        assertEquals(HttpStatusCode.NotFound, client.get("$API_V1/comics/404").status)
        assertEquals(HttpStatusCode.NotFound, client.get("$API_V1/comics/batman").status)
    }

    @Test
    fun testCreatorAndStoryArcDetail() = longboxServer {
        // Given
        metron.issues += absoluteBatman
        val client = signedIn()

        // When
        val creator = client.get("$API_V1/creators/${FakeMetron.WRITER_ID}")
        val arc = client.get("$API_V1/arcs/6")

        // Then
        assertEquals("Scott Snyder", creator.body<ComicBookCreatorDto>().name)
        assertEquals("The Zoo", arc.body<StoryArcDto>().name)
    }

    @Test
    fun testCatalogOfflineIsBadGateway() = longboxServer {
        // Given: Metron is unreachable from the server
        metron.isOffline = true

        // When
        val response = signedIn().get("$API_V1/comics/42")

        // Then
        assertEquals(HttpStatusCode.BadGateway, response.status)
        assertEquals("upstream_unavailable", response.body<ApplicationErrorDto>().code)
    }

    @Test
    fun testUnexpectedErrorsDoNotLeakDetails() = longboxServer {
        // Given: Metron is broken, which is the server's business and not the client's
        metron.failWith = HttpStatusCode.InternalServerError

        // When
        val response = signedIn().get("$API_V1/comics/42")

        // Then
        assertEquals(HttpStatusCode.BadGateway, response.status)
        assertEquals(ApplicationErrorDto("upstream_error", "Catalog error"), response.body<ApplicationErrorDto>())
        assertFalse("Metron" in response.bodyAsText())
    }

    @Test
    fun testReleasesForAWeek() = longboxServer {
        // Given: two of the week's comics, and one from the week after
        metron.issues += listOf(
            FakeMetron.Issue(1, "", "Absolute Batman", "1", storeDate = "2024-10-09", publisher = "DC Comics"),
            FakeMetron.Issue(2, "", "Ultimate Spider-Man", "10", storeDate = "2024-10-09", publisher = "Marvel"),
            FakeMetron.Issue(3, "", "Absolute Wonder Woman", "1", storeDate = "2024-10-23", publisher = "DC Comics"),
        )

        // When: no publishers are named
        val response = signedIn().get("$API_V1/releases?from=2024-10-06&to=2024-10-12")

        // Then: every default publisher's
        val releases = response.body<ReleasesResponse>()
        assertEquals("2024-10-06", releases.from)
        assertEquals("2024-10-12", releases.to)
        assertEquals(setOf(1L, 2L), releases.comics.map { it.id }.toSet())
        assertEquals(NEW_RELEASE_PUBLISHERS, askedPublishers())
    }

    /** The publishers whose releases Metron was asked for. */
    private fun ServerUnderTest.askedPublishers() = metron.requests.mapNotNull { it.url.parameters["publisher_name"] }.toSet()

    @Test
    fun testReleasesForChosenPublishers() = longboxServer {
        // When
        val response = signedIn().get("$API_V1/releases?from=2024-10-06&to=2024-10-12&publisher=Image&publisher=%20Oni%20Press%20&publisher=Image&publisher=")

        // Then: trimmed, deduplicated, blanks dropped
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf("Image", "Oni Press"), metron.requests.map { it.url.parameters["publisher_name"] })
    }

    @Test
    fun testReleasesRejectTooManyOrOverlongPublishers() = longboxServer {
        // Given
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
        assertEquals((1..20).map { "P$it" }.toSet(), askedPublishers())
    }

    @Test
    fun testReleasesAllowUpToTwoWeeks() = longboxServer {
        // Given
        val client = signedIn()

        // When / Then: 13 days apart is fine, 14 is one day too many
        assertEquals(HttpStatusCode.OK, client.get("$API_V1/releases?from=2024-10-06&to=2024-10-19").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/releases?from=2024-10-06&to=2024-10-20").status)
    }

    @Test
    fun testReleasesRejectBadRanges() = longboxServer {
        // Given
        val client = signedIn()

        // When / Then: missing, unreadable, or backwards dates never reach Metron
        for (query in listOf("", "?from=2024-10-06", "?from=next-week&to=2024-10-12", "?from=2024-10-12&to=2024-10-06")) {
            assertEquals(HttpStatusCode.BadRequest, client.get("$API_V1/releases$query").status, "\"$query\"")
        }
        assertTrue(metron.requests.isEmpty())
    }

    @Test
    fun testCatalogRateLimitIsPassedOn() = longboxServer {
        // Given
        metron.failWith = HttpStatusCode.TooManyRequests
        metron.retryAfterSeconds = 120

        // When
        val response = signedIn().get("$API_V1/releases?from=2024-10-06&to=2024-10-12")

        // Then
        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        assertEquals(120L, response.body<ApplicationErrorDto>().retryAfterSeconds)
    }

    @Test
    fun testComicDetailTakesComicVinesSummaryAndArcs() = longboxWithComicVine {
        // Given: Metron says which ComicVine issue its issue 42 is
        metron.issues += absoluteBatman.copy(cvId = FakeComicVine.ISSUE_ID, summary = "Metron's own words.")

        // When
        val comic = signedIn().get("$API_V1/comics/42").body<ComicBookDto>()

        // Then: the arc says which catalog it's from
        assertTrue(comic.summary.orEmpty().startsWith("DC'S MAJOR 2025 EVENT IS HERE!"), comic.summary)
        assertEquals(listOf(StoryArcRefDto(FakeComicVine.ARC_ID, "\"Justice League\" DC K.O.", source = "comicvine")), comic.storyArcs)
    }

    @Test
    fun testStoryArcFromComicVine() = longboxWithComicVine {
        // Given
        metron.issues += absoluteBatman.copy(arcs = listOf(FakeMetron.Arc(FakeComicVine.ARC_ID, "The Zoo")))
        val client = signedIn()

        // When
        val fromComicVine = client.get("$API_V1/arcs/${FakeComicVine.ARC_ID}?source=comicvine").body<StoryArcDto>()
        val fromMetron = client.get("$API_V1/arcs/${FakeComicVine.ARC_ID}").body<StoryArcDto>()

        // Then: the same number, two different arcs
        assertEquals("\"Justice League\" DC K.O." to "comicvine", fromComicVine.name to fromComicVine.source)
        assertEquals("The Zoo", fromMetron.name)
    }

    @Test
    fun testStoryArcFromAnUnknownSourceIsNotFound() = longboxServer {
        // Given
        val client = signedIn()

        // When / Then
        assertEquals(HttpStatusCode.NotFound, client.get("$API_V1/arcs/6?source=marvel").status)
        assertEquals(HttpStatusCode.NotFound, client.get("$API_V1/arcs/6?source=Not%20A%20Name").status)
    }

    @Test
    fun testIdsThatArentIdsAreNotFound() = longboxServer {
        // Given: the routes parse ids, so the service never sees one that can't exist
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
    }

    @Test
    fun testAScanForAContainerIdThatIsntOneIsStillAdded() = longboxServer {
        // Given
        val client = signedIn()

        // When
        val response = client.post("$API_V1/collection/scans") { jsonBody(ScanRequest("759606095582", "00111", targetContainerId = "not-a-uuid")) }

        // Then: best effort, the scan lands unsorted rather than being lost
        assertEquals(HttpStatusCode.Accepted, response.status)
        assertNull(response.body<ComicBookCollectionEntryDto>().containerId)
    }

    @Test
    fun testALookupIsPausedResumedAndStoppedByItsOwnerOnly() = longboxServer {
        // Given: a lookup that hasn't been answered (FEAT-52)
        metron.hold = CompletableDeferred()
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

    @Test
    fun testCatalogIdsThatArentNumbersAreNotFound() = longboxServer {
        // Given
        val client = signedIn()

        // When / Then
        listOf("comics", "creators", "arcs").forEach { assertEquals(HttpStatusCode.NotFound, client.get("$API_V1/$it/not-a-number").status, it) }
    }

    @Test
    fun testAComicFromBeforeBarcodesIsAddedToABox() = longboxServer {
        // Given: Metron has no barcode for it either (FEAT-55)
        metron.issues += FakeMetron.Issue(77, upc = "", series = "Conan the Barbarian", number = "1", storeDate = "1970-10-01", publisher = "Marvel")
        val client = signedIn()
        val box = client.givenContainer("Long Box 1", "LONG_BOX")
        suspend fun add(mutationId: String) =
            client.post("$API_V1/collection/comics") { jsonBody(AddComicBookRequest(77, mutationId, targetContainerId = box.id)) }

        // When: sent twice, as when the first answer is lost, and then another copy
        val added = add("add-1")
        add("add-1")
        val another = add("add-2")

        // Then
        assertEquals(HttpStatusCode.Created, added.status)
        val entry = added.body<ComicBookCollectionEntryDto>()
        assertEquals("Conan the Barbarian", entry.comicBook?.series?.name)
        assertNull(entry.comicBook?.upc)
        assertEquals("IN_BOX", entry.state)
        assertEquals(box.id, entry.containerId)
        assertEquals(entry.id to 2, another.body<ComicBookCollectionEntryDto>().let { it.id to it.copyCount })
        assertEquals(listOf(entry.id to 2), client.library().map { it.id to it.copyCount })
        // Apps from before FEAT-55 fail to read the whole collection over a null here
        assertTrue("\"scannedCode\":\"\"" in client.get("$API_V1/collection").bodyAsText())
    }

    @Test
    fun testAComicWithoutABarcodeGoesInAndOutOfABoxAndIsRemoved() = longboxServer {
        // Given (FEAT-55)
        metron.issues += absoluteBatman
        val client = signedIn()
        val box = client.givenContainer("Long Box 1", "LONG_BOX")
        val id = client.post("$API_V1/collection/comics") { jsonBody(AddComicBookRequest(42)) }.body<ComicBookCollectionEntryDto>().id

        // When / Then
        client.post("$API_V1/containers/${box.id}/entries") { jsonBody(MoveComicBookCollectionEntryToContainerRequest(id)) }
        assertEquals("IN_BOX" to "", client.library().single().let { it.state to it.scannedBarcode })
        assertEquals(HttpStatusCode.NoContent, client.delete("$API_V1/containers/${box.id}/entries/$id").status)
        assertEquals("IN_STACK", client.library().single().state)
        assertEquals(HttpStatusCode.BadRequest, client.delete("$API_V1/collection/$id/link").status)
        assertEquals(HttpStatusCode.NoContent, client.delete("$API_V1/collection/$id").status)
        assertTrue(client.library().isEmpty())
    }

    @Test
    fun testAddingAComicTheCatalogDoesntHaveIsNotFound() = longboxServer {
        // When / Then
        assertEquals(HttpStatusCode.NotFound, signedIn().post("$API_V1/collection/comics") { jsonBody(AddComicBookRequest(404)) }.status)
        assertEquals(HttpStatusCode.Unauthorized, jsonClient().post("$API_V1/collection/comics") { jsonBody(AddComicBookRequest(42)) }.status)
    }

    private companion object {
        /** Absolute Batman #1's cover, if Metron's barcode for it had a digit wrong. */
        const val MISTYPED_IN_METRON = "07148602498900111"
    }
}
