package com.guturner.longbox.server.collecting.clients.metron.entities

import com.guturner.longbox.contract.collecting.dtos.ComicBookDto
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorDto
import com.guturner.longbox.contract.crediting.mappers.ComicBookCreatorMapper
import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import com.guturner.longbox.contract.sorting.mappers.StoryArcMapper
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.map
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.constants.DEFAULT_PULL_LIST_PUBLISHERS
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository
import com.guturner.longbox.domain.sorting.entities.StoryArc
import com.guturner.longbox.server.collecting.clients.metron.MetronClient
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
    ComicBookBarcodeRepository {

    private val releasesCache = ConcurrentHashMap<String, Pair<Instant, List<ComicBook>>>()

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
        val match = matches.firstOrNull()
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

    override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> =
        cachedOrFetch(
            table = "catalog_creator",
            id = id.value,
            ttl = REFERENCE_TTL,
            decode = { ComicBookCreatorMapper.asComicBookCreator(json.decodeFromString(ComicBookCreatorDto.serializer(), it)) },
            encode = { json.encodeToString(ComicBookCreatorDto.serializer(), ComicBookCreatorMapper.asComicBookCreatorDto(it)) },
            fetch = { metron.creator(id.value).map { dto -> dto?.let(MetronMapper::asCreator) } },
        )

    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> =
        cachedOrFetch(
            table = "catalog_arc",
            id = id.value,
            ttl = REFERENCE_TTL,
            decode = { StoryArcMapper.asStoryArc(json.decodeFromString(StoryArcDto.serializer(), it)) },
            encode = { json.encodeToString(StoryArcDto.serializer(), StoryArcMapper.asStoryArcDto(it)) },
            fetch = { metron.arc(id.value).map { dto -> dto?.let(MetronMapper::asStoryArc) } },
        )

    override suspend fun findComicBookReleasesInRange(from: CalendarDate, to: CalendarDate): Result<List<ComicBook>> {
        val key = "$from..$to"
        releasesCache[key]?.let { (at, comics) -> if (at.isAfter(now().minus(RELEASES_TTL))) return Result.Success(comics) }

        val all = mutableListOf<ComicBook>()
        for (publisherName in DEFAULT_PULL_LIST_PUBLISHERS) {
            when (val page = metron.releases(from.toString(), to.toString(), publisherName)) {
                is Result.Failure -> return page

                is Result.Success -> {
                    // Metron list results omit the publisher; the id is unknown here, the name is what we filtered on.
                    val publisher = ComicBookPublisher(PublisherId(0), publisherName)
                    all += page.value.map { MetronMapper.asReleaseComic(it, publisher) }
                }
            }
        }
        val distinct = all.distinctBy { it.id }
        releasesCache[key] = now() to distinct
        return Result.Success(distinct)
    }

    private suspend fun fetchAndStoreIssue(id: Long): Result<ComicBook?> =
        when (val result = metron.issue(id)) {
            is Result.Failure -> result

            is Result.Success -> {
                val comic = result.value?.let(MetronMapper::asComicBook)
                if (comic != null) {
                    val payload = json.encodeToString(ComicBookDto.serializer(), ComicBookMapper.asComicBookDto(comic))
                    db.transaction { upsertPayload("catalog_issue", id, payload) }
                }
                Result.Success(comic)
            }
        }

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

    private suspend fun readPayload(table: String, id: Long): Pair<String, Instant>? {
        require(table in CACHE_TABLES) // table names are never user input; guard anyway
        return db.transaction {
            prepare("select payload::text as payload, fetched_at from $table where id = ?", id)
                .querySingle { rs -> rs.getString("payload") to rs.instant("fetched_at")!! }
        }
    }

    private fun Connection.upsertPayload(table: String, id: Long, payload: String) {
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

    private fun Connection.upsertUpc(code: String, issueId: Long?) {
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
        val CACHE_TABLES = setOf("catalog_issue", "catalog_creator", "catalog_arc")
        val NEGATIVE_TTL: Duration = Duration.ofHours(12)
        val RECENT_ISSUE_TTL: Duration = Duration.ofDays(2)
        val ISSUE_TTL: Duration = Duration.ofDays(30)
        val REFERENCE_TTL: Duration = Duration.ofDays(30)
        val RELEASES_TTL: Duration = Duration.ofHours(6)
    }
}

private fun Result<ComicBook>.asNullable(): Result<ComicBook?> = when (this) {
    is Result.Success -> this
    is Result.Failure -> if (error == ApplicationError.NotFound) Result.Success(null) else this
}
