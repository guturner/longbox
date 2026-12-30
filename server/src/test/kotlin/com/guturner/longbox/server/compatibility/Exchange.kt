package com.guturner.longbox.server.compatibility

import com.guturner.longbox.contract.collecting.dtos.AddComicBookRequest
import com.guturner.longbox.contract.collecting.dtos.CatalogLookupRequest
import com.guturner.longbox.contract.collecting.dtos.ComicBookAliasDto
import com.guturner.longbox.contract.collecting.dtos.LinkEntryRequest
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.marketplace.dtos.PreferredSellersDto
import com.guturner.longbox.contract.pulling.dtos.PullListChangeDto
import com.guturner.longbox.contract.pulling.dtos.PullListChangesRequest
import com.guturner.longbox.contract.pulling.dtos.PullListEntryDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkDto
import com.guturner.longbox.contract.pulling.dtos.PullListMarkKind
import com.guturner.longbox.contract.pulling.dtos.SeriesExclusionDto
import com.guturner.longbox.contract.scanning.dtos.ScanRequest
import com.guturner.longbox.contract.session.dtos.GoogleSignInRequest
import com.guturner.longbox.contract.session.dtos.RefreshRequest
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
import com.guturner.longbox.contract.tagging.dtos.AttachUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.SaveUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcSortDto
import com.guturner.longbox.server.ABSOLUTE_BATMAN_1
import com.guturner.longbox.server.FakeMetron
import com.guturner.longbox.server.StandIns
import com.guturner.longbox.server.apiJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.encodeToJsonElement

/**
 * One request an app sends, and what the server answered when the release was recorded. Ids the server makes up can't
 * be recorded, so [keeps] names where in the answer to find one ("box" to "id"), and later requests say "{box}". So
 * does the recorded answer, which keeps session tokens out of the file too. "{thisWeek}" is the week it's replayed in,
 * since the server forgets the pull list's old ones.
 */
@Serializable
data class Exchange(
    val method: String,
    val path: String,
    val body: JsonElement? = null,
    val keeps: Map<String, String> = emptyMap(),
    /** Sent once every scan before it has been looked up. Any queued after that stay pending. */
    val afterLookups: Boolean = false,
    val status: Int = 0,
    val answer: JsonElement? = null,
) {
    override fun toString() = "$method $path"
}

/**
 * Everything the apps ask of the server, as this version of them says it: what gets recorded when a version is
 * released. When an app starts sending something new, add it here.
 */
object CurrentApps {
    private inline fun <reified T> body(value: T): JsonElement = apiJson.encodeToJsonElement(value)

    private const val CONTAINERS = "$API_V1/containers"
    private const val COLLECTION = "$API_V1/collection"
    private const val ARCS = "$API_V1/story-arcs"

    /** On no list of Metron's, so it's linked by hand. */
    private const val UNKNOWN_UPC = "071486024989"

    /** Signing in itself goes by way of a browser (BrowserSignInRoutesTest); apps from before FIX-103 sent an ID token. */
    private val session = listOf(
        Exchange("GET", "$API_V1/server"),
        Exchange(
            "POST",
            "$API_V1/auth/google",
            body(GoogleSignInRequest(StandIns.OWNER_GOOGLE_TOKEN, client = "native")),
            keeps = mapOf("access" to "accessToken", "refresh" to "refreshToken"),
        ),
        Exchange("GET", "$API_V1/auth/me"),
    )

    private val scanning = listOf(
        Exchange("POST", CONTAINERS, body(CreateContainerRequest("Long Box 1", "LONG_BOX", clientMutationId = "make-box")), keeps = mapOf("box" to "id")),
        Exchange("POST", CONTAINERS, body(CreateContainerRequest("", "SHORT_BOX")), keeps = mapOf("other" to "id")),
        Exchange(
            "POST",
            "$COLLECTION/scans",
            body(ScanRequest(ABSOLUTE_BATMAN_1.take(12), ABSOLUTE_BATMAN_1.drop(12), "scan-1", targetContainerId = "{box}")),
            keeps = mapOf("comic" to "id"),
        ),
        Exchange("PUT", "$COLLECTION/{comic}/lookup", body(CatalogLookupRequest("PAUSE"))),
        Exchange("PUT", "$COLLECTION/{comic}/lookup", body(CatalogLookupRequest("RESUME"))),
        Exchange("POST", "$COLLECTION/scans", body(ScanRequest(UNKNOWN_UPC, "00111", "scan-2")), keeps = mapOf("unmatched" to "id")),
        Exchange("GET", COLLECTION, afterLookups = true),
        Exchange("PUT", "$COLLECTION/{unmatched}/link", body(LinkEntryRequest(COMIC_ID))),
        Exchange("DELETE", "$COLLECTION/{unmatched}/link"),
        Exchange("PUT", "$COLLECTION/comics/$COMIC_ID/alias", body(ComicBookAliasDto("Batman: Absolute", "0.5"))),
        Exchange("POST", "$COLLECTION/comics", body(AddComicBookRequest(COMIC_ID, "add-1", targetContainerId = "{box}"))),
    )

    private val catalog = listOf(
        "comics/$COMIC_ID",
        "creators/${FakeMetron.WRITER_ID}",
        "arcs/$ARC_ID",
        "releases?from=2026-12-13&to=2026-12-19&publisher=DC%20Comics",
        "catalog/publishers?q=dc",
        "catalog/series?q=batman",
        "catalog/arcs?q=zoo",
        "catalog/issues?seriesId=9000&number=1",
        "catalog/issues?barcode=$ABSOLUTE_BATMAN_1",
    ).map { Exchange("GET", "$API_V1/$it") }

    private val shelves = listOf(
        Exchange("PATCH", "$CONTAINERS/{box}", body(RenameContainerRequest("Events"))),
        Exchange("PATCH", "$CONTAINERS/{box}/label", body(UpdateContainerLabelRequest("BATMAN", "BATS", "BELOW", showInQr = false))),
        Exchange("PUT", "$CONTAINERS/{box}/entry-sort", body(UpdateContainerEntrySortRequest(listOf(EntrySortLevelDto("TITLE", ascending = false))))),
        Exchange("PUT", "$CONTAINERS/library-sort", body(LibrarySortDto(listOf(EntrySortLevelDto("TITLE"))))),
        Exchange("PUT", "$CONTAINERS/order", body(ReorderContainersRequest(listOf("{other}", "{box}")))),
        Exchange("PUT", "$CONTAINERS/layout", body(UpdateContainerLayoutRequest(listOf("{box}", null, "{other}")))),
        Exchange("POST", "$CONTAINERS/{box}/dividers", body(SaveComicBookDividerRequest("1.1 Owls", "PINK", 0)), keeps = mapOf("divider" to "dividers.0.id")),
        Exchange("PUT", "$CONTAINERS/{box}/dividers/{divider}", body(SaveComicBookDividerRequest("1.2 Joker", "GREEN"))),
        Exchange("PUT", "$CONTAINERS/{box}/dividers/{divider}/position", body(MoveComicBookDividerRequest(1))),
        Exchange("GET", CONTAINERS),
        Exchange("DELETE", "$CONTAINERS/{box}/dividers/{divider}"),
        Exchange("DELETE", "$CONTAINERS/{box}/entries/{comic}"),
        Exchange("POST", "$CONTAINERS/{box}/entries", body(MoveComicBookCollectionEntryToContainerRequest("{comic}"))),
    )

    private val arcs = listOf(
        Exchange("POST", ARCS, body(SaveUserStoryArcRequest("Reading order", "Mine.", color = "RED", alias = "1.1")), keeps = mapOf("arc" to "id")),
        Exchange("PUT", "$ARCS/{arc}", body(SaveUserStoryArcRequest("Reading order", color = "GREEN"))),
        Exchange("PUT", "$ARCS/sort", body(UserStoryArcSortDto("NAME", ascending = false))),
        Exchange("POST", "$ARCS/{arc}/entries", body(AttachUserStoryArcRequest(listOf("{comic}")))),
        Exchange("GET", ARCS),
        Exchange("GET", COLLECTION),
        Exchange("DELETE", "$ARCS/{arc}/entries/{comic}"),
        Exchange("DELETE", "$ARCS/{arc}"),
    )

    private val pullList = PullListEntryDto.Series(9000, "Absolute Batman", "DC Comics", fromIssue = "1", toIssue = "12").let { series ->
        listOf(
            Exchange(
                "POST",
                "$API_V1/pull-list/changes",
                body(
                    PullListChangesRequest(
                        listOf(
                            PullListChangeDto.AddEntry(PullListEntryDto.Publisher("DC Comics", listOf(SeriesExclusionDto(1, "Teen Titans Go!")))),
                            PullListChangeDto.AddEntry(series),
                            PullListChangeDto.RemoveEntry(series),
                            PullListChangeDto.Mark(PullListMarkDto("{thisWeek}", COMIC_ID, PullListMarkKind.PICKED_UP), marked = true),
                        ),
                    ),
                ),
            ),
            Exchange("GET", "$API_V1/pull-list"),
        )
    }

    private val marketplace = listOf(
        Exchange("PUT", "$API_V1/marketplace/preferred-sellers", body(PreferredSellersDto(listOf("mycomicshop")))),
        Exchange("GET", "$API_V1/marketplace/preferred-sellers"),
        Exchange("GET", "$API_V1/marketplace/preferred-listing?series=Absolute%20Batman&issue=1"),
        Exchange("GET", "$API_V1/marketplace/listings?series=Absolute%20Batman&issue=1&printing=1&grade=NEAR_MINT&slab=RAW"),
    )

    private val upkeep = listOf(Exchange("GET", "$API_V1/api-usage?range=hour"), Exchange("GET", "$API_V1/diagnostics"))

    private val leaving = listOf(
        Exchange("DELETE", "$COLLECTION/{comic}"),
        Exchange("DELETE", "$CONTAINERS/{box}"),
        Exchange("POST", "$API_V1/auth/refresh", body(RefreshRequest("{refresh}")), keeps = mapOf("access" to "accessToken", "refresh" to "refreshToken")),
        Exchange("POST", "$API_V1/auth/logout"),
    )

    val exchanges: List<Exchange> = session + scanning + catalog + shelves + arcs + pullList + marketplace + upkeep + leaving

    const val COMIC_ID = 140_000L
    const val ARC_ID = 501L
}
