package com.guturner.longbox.server.collecting.clients.metron.entities

import com.guturner.longbox.contract.collecting.dtos.ComicBookDto
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorDto
import com.guturner.longbox.contract.crediting.mappers.ComicBookCreatorMapper
import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import com.guturner.longbox.contract.sorting.mappers.StoryArcMapper
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCrossReferenceRepository
import com.guturner.longbox.domain.collecting.repositories.IssueDetailsRepository
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.map
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.constants.NEW_RELEASE_PUBLISHERS
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.scanning.results.ComicBookBarcodeParseResult
import com.guturner.longbox.server.collecting.clients.metron.MetronClient
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronArc
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssue
import com.guturner.longbox.server.collecting.clients.metron.mappers.MetronMapper
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.instant
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import kotlinx.serialization.json.Json
import java.sql.Connection
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * Read-through cache in front of Metron. Metron asks API users to cache and to avoid
 * re-requesting unchanged data; this keeps repeat views of the library at zero API calls.
 */
class CachedMetronCatalog(
    private val db: Database,
    private val metron: MetronClient,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val now: () -> Instant = Instant::now,
) : ComicBookCatalogRepository,
    ComicBookCatalogSearchRepository,
    ComicBookBarcodeRepository,
    StoryArcCatalogRepository,
    IssueDetailsRepository,
    ComicBookCrossReferenceRepository {

    override val source: IntegrationId = IntegrationId.METRON

    /** Keyed by date range and publisher, so pull lists sharing a publisher share its fetch. */
    private val releasesCache = ConcurrentHashMap<String, Pair<Instant, List<ComicBook>>>()
    private val publisherSearchCache = ConcurrentHashMap<String, Pair<Instant, List<ComicBookPublisher>>>()
    private val seriesSearchCache = ConcurrentHashMap<String, Pair<Instant, List<ComicBookSeriesSummary>>>()
    private val arcSearchCache = ConcurrentHashMap<String, Pair<Instant, List<StoryArcRef>>>()

    override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> {
        val cached = db.transaction {
            prepare("select issue_id, fetched_at from catalog_upc where code = ?", barcode)
                .querySingle { rs -> (rs.getObject("issue_id") as Long?) to rs.instant("fetched_at")!! }
        }
        if (cached != null) {
            val (issueId, fetchedAt) = cached
            if (issueId != null) return findComicBookById(ComicBookId(issueId)).asNullable()
            if (fetchedAt.isAfter(now().minus(NEGATIVE_TTL))) return Result.Success(null)
        }

        val matches = when (val result = metron.issuesByUpc(barcode)) {
            is Result.Failure -> return result
            is Result.Success -> result.value
        }
        val match = matches.singleOrNull() ?: matches.firstOrNull()?.takeIf { barcode.length == SUPPLEMENTED_CODE_LENGTH }
        if (match == null) {
            db.transaction { upsertUpc(barcode, null) }
            return Result.Success(null)
        }
        return when (val detail = fetchAndStoreIssue(match.id)) {
            is Result.Failure -> detail

            is Result.Success -> {
                db.transaction { upsertUpc(barcode, match.id) }
                Result.Success(detail.value)
            }
        }
    }

    override suspend fun findComicBookById(id: ComicBookId): Result<ComicBook> {
        val cached = readPayload("catalog_issue", id.value)
        val comic = cached?.let { ComicBookMapper.asComicBook(json.decodeFromString(ComicBookDto.serializer(), it.first)) }
        if (cached != null && comic != null && cached.second.isAfter(now().minus(issueTtl(comic)))) return Result.Success(comic)

        return when (val fresh = fetchAndStoreIssue(id.value)) {
            is Result.Success -> fresh.value?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)

            // Serve stale data rather than failing when Metron is unavailable or we are throttled.
            is Result.Failure -> comic?.let { Result.Success(it) } ?: fresh
        }
    }

    override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> = cachedOrFetch(
        table = "catalog_creator",
        id = id.value,
        ttl = REFERENCE_TTL,
        decode = { ComicBookCreatorMapper.asComicBookCreator(json.decodeFromString(ComicBookCreatorDto.serializer(), it)) },
        encode = { json.encodeToString(ComicBookCreatorDto.serializer(), ComicBookCreatorMapper.asComicBookCreatorDto(it)) },
        fetch = { metron.creator(id.value).map { dto -> dto?.let(MetronMapper::asCreator) } },
    )

    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> {
        if (id.source != source) return Result.Failure(ApplicationError.NotFound)
        var fetched: MetronArc? = null
        val arc = cachedOrFetch(
            table = "catalog_arc",
            id = id.value,
            ttl = REFERENCE_TTL,
            decode = { StoryArcMapper.asStoryArc(json.decodeFromString(StoryArcDto.serializer(), it)) },
            encode = { json.encodeToString(StoryArcDto.serializer(), StoryArcMapper.asStoryArcDto(it)) },
            fetch = { metron.arc(id.value).map { dto -> dto?.also { fetched = it }?.let(MetronMapper::asStoryArc) } },
        )
        fetched?.let { dto -> db.transaction { recordCrossReferences("catalog_arc", id.value, dto.cvId) } }
        return arc
    }

    /**
     * Metron's own summary, arcs and characters come with the issue itself, so they're always known (FEAT-45) — except
     * characters for an issue cached before FEAT-49, which stay null until [findIssueDetails] fetches it again.
     */
    override suspend fun cachedIssueDetails(comicBooks: Collection<ComicBook>): Map<ComicBookId, IssueDetails> =
        comicBooks.associate { it.id to it.issueDetails() }

    /**
     * The issue's own details. One cached before FEAT-49 is fetched again for its characters, and saved, so the library
     * has them from then on. A spent budget or a rejected login is passed on, so a background refresh stops asking;
     * anything else keeps what's cached.
     */
    override suspend fun findIssueDetails(comicBook: ComicBook): Result<IssueDetails> {
        if (comicBook.characters != null) return Result.Success(comicBook.issueDetails())
        return when (val fresh = fetchAndStoreIssue(comicBook.id.value)) {
            is Result.Success -> Result.Success((fresh.value ?: comicBook.copy(characters = emptyList())).issueDetails())

            is Result.Failure ->
                if (fresh.error is ApplicationError.RateLimited ||
                    fresh.error == ApplicationError.Unauthorized
                ) {
                    fresh
                } else {
                    Result.Success(comicBook.issueDetails())
                }
        }
    }

    private fun ComicBook.issueDetails() = IssueDetails(summary, storyArcs, characters)

    /** The issue's ComicVine id from its Metron record, fetching the issue again if it was cached before FEAT-45. */
    override suspend fun findComicBookIdIn(
        id: ComicBookId,
        target: IntegrationId,
    ): Result<Long?> {
        if (target == source) return Result.Success(id.value)
        if (target != IntegrationId.COMICVINE) return Result.Success(null)
        readCrossReference("catalog_issue", id.value)?.let { return Result.Success(it.value) }
        return fetchAndStoreIssueRecord(id.value).map { it?.cvId }
    }

    /** The arc's ComicVine id from its Metron record, fetching the arc if it was cached before FEAT-45. */
    override suspend fun findStoryArcIdIn(
        id: StoryArcId,
        target: IntegrationId,
    ): Result<StoryArcId?> {
        if (id.source == target) return Result.Success(id)
        if (id.source != source || target != IntegrationId.COMICVINE) return Result.Success(null)
        readCrossReference("catalog_arc", id.value)?.let { return Result.Success(it.value?.let { cvId -> StoryArcId(cvId, target) }) }
        return when (val fresh = metron.arc(id.value)) {
            is Result.Failure -> fresh

            is Result.Success -> {
                val dto = fresh.value ?: return Result.Success(null)
                val payload = json.encodeToString(StoryArcDto.serializer(), StoryArcMapper.asStoryArcDto(MetronMapper.asStoryArc(dto)))
                db.transaction {
                    upsertPayload("catalog_arc", id.value, payload)
                    recordCrossReferences("catalog_arc", id.value, dto.cvId)
                }
                Result.Success(dto.cvId?.let { StoryArcId(it, target) })
            }
        }
    }

    override suspend fun findComicBookReleasesInRange(
        from: CalendarDate,
        to: CalendarDate,
        publisherNames: Set<String>,
    ): Result<List<ComicBook>> {
        val all = mutableListOf<ComicBook>()
        for (publisherName in publisherNames.ifEmpty { NEW_RELEASE_PUBLISHERS }) {
            when (val releases = releasesFor(from, to, publisherName)) {
                is Result.Failure -> return releases
                is Result.Success -> all += releases.value
            }
        }
        return Result.Success(all.distinctBy { it.id })
    }

    override suspend fun searchPublishers(query: String): Result<List<ComicBookPublisher>> {
        val name = query.trim()
        if (name.length < MIN_SEARCH_LENGTH) return Result.Success(emptyList())
        return cachedSearch(publisherSearchCache, name.lowercase()) {
            metron.publishers(name).map { publishers -> publishers.map(MetronMapper::asPublisher).sortedBy { it.name.lowercase() } }
        }
    }

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> {
        val name = query.trim()
        if (name.length < MIN_SEARCH_LENGTH) return Result.Success(emptyList())
        return cachedSearch(arcSearchCache, name.lowercase()) {
            metron.arcs(name).map { arcs -> arcs.map(MetronMapper::asStoryArcRef).sortedBy { it.name.lowercase() } }
        }
    }

    override suspend fun searchSeries(
        query: String,
        publisherId: PublisherId?,
    ): Result<List<ComicBookSeriesSummary>> {
        val name = query.trim()
        // Within one publisher an empty query browses its series; catalog-wide it would be everything.
        if (publisherId == null && name.length < MIN_SEARCH_LENGTH) return Result.Success(emptyList())
        return cachedSearch(seriesSearchCache, "${publisherId?.value}|${name.lowercase()}") {
            metron.series(name, publisherId?.value).map { items -> items.mapNotNull(MetronMapper::asSeriesSummary) }
        }
    }

    /**
     * Each issue of [seriesId] numbered [issueNumber], in full: what a scan is linked to by hand (FIX-93). Rarely more
     * than one, and each is looked up through the cache, which also keeps it for the link.
     */
    override suspend fun searchIssues(
        seriesId: ComicBookSeriesId,
        issueNumber: String,
    ): Result<List<ComicBook>> {
        val number = issueNumber.trim().removePrefix("#").trim()
        if (number.isEmpty()) return Result.Success(emptyList())
        val matches = when (val found = metron.issuesInSeries(seriesId.value, number)) {
            is Result.Failure -> return found
            is Result.Success -> found.value.take(MAX_ISSUE_MATCHES)
        }
        val comics = mutableListOf<ComicBook>()
        for (match in matches) {
            when (val comic = findComicBookById(ComicBookId(match.id))) {
                is Result.Failure -> if (comic.error != ApplicationError.NotFound) return comic
                is Result.Success -> comics += comic.value
            }
        }
        return Result.Success(comics)
    }

    /**
     * Each issue Metron lists under [barcode] in any form it may hold it, in full, by cover date: for a 1976-1993
     * newsstand code, that month's issue of each year (Conan the Barbarian's 0714860249808 is on #65, #77, #89 and
     * #101), to pick the one in hand from (FIX-101). Each is looked up through the cache, which keeps it for the link.
     */
    override suspend fun searchIssuesByBarcode(barcode: String): Result<List<ComicBook>> {
        val parsed = (ComicBookBarcode.parse(barcode) as? ComicBookBarcodeParseResult.Valid)?.barcode ?: return Result.Success(emptyList())
        val ids = linkedSetOf<Long>()
        for (code in parsed.catalogForms) {
            when (val found = metron.issuesByUpc(code)) {
                is Result.Failure -> return found
                is Result.Success -> found.value.forEach { ids += it.id }
            }
        }
        val comics = mutableListOf<ComicBook>()
        for (id in ids.take(MAX_BARCODE_MATCHES)) {
            when (val comic = findComicBookById(ComicBookId(id))) {
                is Result.Failure -> if (comic.error != ApplicationError.NotFound) return comic
                is Result.Success -> comics += comic.value
            }
        }
        return Result.Success(comics.sortedWith(compareBy(nullsLast()) { it.coverDate }))
    }

    private suspend fun releasesFor(
        from: CalendarDate,
        to: CalendarDate,
        publisherName: String,
    ): Result<List<ComicBook>> {
        val key = "$from..$to|$publisherName"
        releasesCache[key]?.let { (at, comics) -> if (at.isAfter(now().minus(RELEASES_TTL))) return Result.Success(comics) }

        return metron.releases(from.toString(), to.toString(), publisherName).map { items ->
            // Metron list results omit the publisher; the id is unknown here, the name is what we filtered on.
            val publisher = ComicBookPublisher(PublisherId(0), publisherName)
            items.map { MetronMapper.asReleaseComic(it, publisher) }.also { releasesCache[key] = now() to it }
        }
    }

    /** Search results change slowly and each miss spends Metron's rate limit, so keep them for a while. */
    private suspend fun <T> cachedSearch(
        cache: ConcurrentHashMap<String, Pair<Instant, List<T>>>,
        key: String,
        fetch: suspend () -> Result<List<T>>,
    ): Result<List<T>> {
        cache[key]?.let { (at, results) -> if (at.isAfter(now().minus(SEARCH_TTL))) return Result.Success(results) }
        return fetch().also { result ->
            if (result is Result.Success) {
                if (cache.size >= MAX_CACHED_SEARCHES) cache.clear() // crude bound; a cold search is one request
                cache[key] = now() to result.value
            }
        }
    }

    private suspend fun fetchAndStoreIssue(id: Long): Result<ComicBook?> = fetchAndStoreIssueRecord(id).map { it?.let(MetronMapper::asComicBook) }

    private suspend fun fetchAndStoreIssueRecord(id: Long): Result<MetronIssue?> = when (val result = metron.issue(id)) {
        is Result.Failure -> result

        is Result.Success -> {
            result.value?.let { issue ->
                val payload = json.encodeToString(ComicBookDto.serializer(), ComicBookMapper.asComicBookDto(MetronMapper.asComicBook(issue)))
                db.transaction {
                    upsertPayload("catalog_issue", id, payload)
                    recordCrossReferences("catalog_issue", id, issue.cvId)
                }
            }
            result
        }
    }

    /** The ComicVine id recorded for a row, wrapped so "recorded as none" differs from "not read yet" (null). */
    private suspend fun readCrossReference(
        table: String,
        id: Long,
    ): CrossReference? {
        require(table in CACHE_TABLES)
        return db.transaction {
            prepare("select cv_id, cross_refs_at from $table where id = ?", id)
                .querySingle { rs -> rs.instant("cross_refs_at")?.let { CrossReference(rs.getObject("cv_id") as Long?) } }
        }
    }

    private fun Connection.recordCrossReferences(
        table: String,
        id: Long,
        cvId: Long?,
    ) {
        require(table in CACHE_TABLES)
        prepare("update $table set cv_id = ?, cross_refs_at = ? where id = ?", cvId, now(), id).update()
    }

    private data class CrossReference(val value: Long?)

    private suspend fun <T : Any> cachedOrFetch(
        table: String,
        id: Long,
        ttl: Duration,
        decode: (String) -> T,
        encode: (T) -> String,
        fetch: suspend () -> Result<T?>,
    ): Result<T> {
        val cached = readPayload(table, id)
        val value = cached?.let { decode(it.first) }
        if (cached != null && value != null && cached.second.isAfter(now().minus(ttl))) return Result.Success(value)

        return when (val fresh = fetch()) {
            is Result.Failure -> value?.let { Result.Success(it) } ?: fresh

            is Result.Success -> {
                val item = fresh.value ?: return Result.Failure(ApplicationError.NotFound)
                db.transaction { upsertPayload(table, id, encode(item)) }
                Result.Success(item)
            }
        }
    }

    private suspend fun readPayload(
        table: String,
        id: Long,
    ): Pair<String, Instant>? {
        require(table in CACHE_TABLES) // table names are never user input; guard anyway
        return db.transaction {
            prepare("select payload::text as payload, fetched_at from $table where id = ?", id)
                .querySingle { rs -> rs.getString("payload") to rs.instant("fetched_at")!! }
        }
    }

    private fun Connection.upsertPayload(
        table: String,
        id: Long,
        payload: String,
    ) {
        require(table in CACHE_TABLES)
        prepare(
            """
            insert into $table (id, payload, fetched_at) values (?, cast(? as jsonb), ?)
            on conflict (id) do update set payload = excluded.payload, fetched_at = excluded.fetched_at
            """.trimIndent(),
            id,
            payload,
            now(),
        ).update()
    }

    private fun Connection.upsertUpc(
        code: String,
        issueId: Long?,
    ) {
        prepare(
            """
            insert into catalog_upc (code, issue_id, fetched_at) values (?, ?, ?)
            on conflict (code) do update set issue_id = excluded.issue_id, fetched_at = excluded.fetched_at
            """.trimIndent(),
            code,
            issueId,
            now(),
        ).update()
    }

    /** Recent books gain credits/arcs in the weeks after release, so refresh them sooner. */
    private fun issueTtl(comicBook: ComicBook): Duration {
        val released = comicBook.storeDate ?: comicBook.coverDate ?: return RECENT_ISSUE_TTL
        val ageDays = Duration.between(Instant.ofEpochSecond(released.epochDay * 86_400), now()).toDays()
        return if (ageDays < 60) RECENT_ISSUE_TTL else ISSUE_TTL
    }

    private companion object {
        /**
         * A 12-digit code and its 5-digit supplement, which name one issue. A shorter code may not (FIX-101): a 2-digit
         * periodical add-on repeats every year, and a bare 12-digit code is a whole series, so when Metron lists one on
         * several issues it's left unmatched, to link by hand, rather than filed as whichever came first.
         */
        const val SUPPLEMENTED_CODE_LENGTH = 17
        val CACHE_TABLES = setOf("catalog_issue", "catalog_creator", "catalog_arc")
        val NEGATIVE_TTL: Duration = Duration.ofHours(12)
        val RECENT_ISSUE_TTL: Duration = Duration.ofDays(2)
        val ISSUE_TTL: Duration = Duration.ofDays(30)
        val REFERENCE_TTL: Duration = Duration.ofDays(30)
        val RELEASES_TTL: Duration = Duration.ofHours(6)
        val SEARCH_TTL: Duration = Duration.ofHours(12)
        const val MIN_SEARCH_LENGTH = 2
        const val MAX_CACHED_SEARCHES = 500

        /** An issue number in one series is rarely shared; a few covers a #1 and its reissue. */
        const val MAX_ISSUE_MATCHES = 5

        /**
         * Most issues listed for one barcode that are looked up: a newsstand code is on one a year, about 18 across
         * its 1976-1993 run (FIX-101). Each new one costs a Metron request; after that they're cached.
         */
        const val MAX_BARCODE_MATCHES = 20
    }
}

private fun Result<ComicBook>.asNullable(): Result<ComicBook?> = when (this) {
    is Result.Success -> this
    is Result.Failure -> if (error == ApplicationError.NotFound) Result.Success(null) else this
}
