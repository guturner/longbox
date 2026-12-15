package com.guturner.longbox.server.collecting.clients.comicvine.entities

import com.guturner.longbox.contract.collecting.dtos.CharacterRefDto
import com.guturner.longbox.contract.collecting.mappers.CatalogSearchMapper
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import com.guturner.longbox.contract.sorting.dtos.StoryArcRefDto
import com.guturner.longbox.contract.sorting.mappers.StoryArcMapper
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCrossReferenceRepository
import com.guturner.longbox.domain.collecting.repositories.IssueDetailsRepository
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineClient
import com.guturner.longbox.server.collecting.clients.comicvine.mappers.ComicVineMapper
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.instant
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.sql.Connection
import java.sql.ResultSet
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * ComicVine's summaries and story arcs for the catalog's issues, cached in Postgres (FEAT-45). ComicVine allows
 * 200 requests per resource per hour, so lists only ever read the cache; issues are looked up one at a time,
 * when a comic is opened or by the background refresh. [crossReferences] (Metron) says which ComicVine issue a
 * catalog issue is.
 */
class CachedComicVineCatalog(
    private val db: Database,
    private val comicVine: ComicVineClient,
    private val crossReferences: ComicBookCrossReferenceRepository,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val now: () -> Instant = Instant::now,
    /**
     * Whether ComicVine answers the `characters` job (FEAT-49). Then details cached before FEAT-49, which have no
     * characters, are looked up again; otherwise they're used as they are, so no budget goes on unused characters.
     */
    private val answersCharacters: Boolean = false,
) : IssueDetailsRepository,
    StoryArcCatalogRepository {

    override val source: IntegrationId = IntegrationId.COMICVINE

    private val arcSearchCache = ConcurrentHashMap<String, Pair<Instant, List<StoryArcRef>>>()
    private val arcRefs = ListSerializer(StoryArcRefDto.serializer())
    private val characterRefs = ListSerializer(CharacterRefDto.serializer())

    /** Only details still fresh count as known, so the background refresh looks expired ones up again. */
    override suspend fun cachedIssueDetails(comicBooks: Collection<ComicBook>): Map<ComicBookId, IssueDetails> {
        if (comicBooks.isEmpty()) return emptyMap()
        val byId = comicBooks.associateBy { it.id.value }
        val rows = db.transaction {
            prepare(
                "$ROW_COLUMNS from integration_issue_details where source = ? and issue_id = any(?)",
                source.value,
                createArrayOf("bigint", byId.keys.toTypedArray()),
            ).queryList(::asRow)
        }
        return rows.filter { row -> byId[row.issueId]?.let { row.isFresh(it) } == true }.associate { ComicBookId(it.issueId) to it.details }
    }

    /** Cached details, else ComicVine's issue. Stale details are better than none when ComicVine can't answer. */
    override suspend fun findIssueDetails(comicBook: ComicBook): Result<IssueDetails> {
        val cached = readRow(comicBook.id)
        if (cached != null && cached.isFresh(comicBook) && !(answersCharacters && cached.details.characters == null)) return Result.Success(cached.details)

        val cvId = when (val found = crossReferences.findComicBookIdIn(comicBook.id, source)) {
            is Result.Failure -> return cached?.let { Result.Success(it.details) } ?: found
            is Result.Success -> found.value
        }
        if (cvId == null) return Result.Success(store(comicBook.id, NOTHING))

        return when (val issue = comicVine.issue(cvId)) {
            is Result.Failure -> cached?.let { Result.Success(it.details) } ?: issue
            is Result.Success -> Result.Success(store(comicBook.id, issue.value?.let(ComicVineMapper::asIssueDetails) ?: NOTHING))
        }
    }

    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> {
        if (id.source != source) return Result.Failure(ApplicationError.NotFound)
        val cached = db.transaction {
            prepare("select payload::text as payload, fetched_at from integration_story_arc where source = ? and arc_id = ?", source.value, id.value)
                .querySingle { rs ->
                    StoryArcMapper.asStoryArc(json.decodeFromString(StoryArcDto.serializer(), rs.getString("payload"))) to rs.instant("fetched_at")!!
                }
        }
        if (cached != null && cached.second.isAfter(now().minus(ARC_TTL))) return Result.Success(cached.first)

        return when (val fresh = comicVine.storyArc(id.value)) {
            is Result.Failure -> cached?.let { Result.Success(it.first) } ?: fresh

            is Result.Success -> {
                val arc = fresh.value?.let(ComicVineMapper::asStoryArc) ?: return Result.Failure(ApplicationError.NotFound)
                val payload = json.encodeToString(StoryArcDto.serializer(), StoryArcMapper.asStoryArcDto(arc))
                db.transaction {
                    prepare(
                        """
                        insert into integration_story_arc (source, arc_id, payload, fetched_at) values (?, ?, cast(? as jsonb), ?)
                        on conflict (source, arc_id) do update set payload = excluded.payload, fetched_at = excluded.fetched_at
                        """.trimIndent(),
                        source.value,
                        id.value,
                        payload,
                        now(),
                    ).update()
                }
                Result.Success(arc)
            }
        }
    }

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> {
        val name = ComicVineClient.cleanQuery(query)
        if (name.length < MIN_SEARCH_LENGTH) return Result.Success(emptyList())
        val key = name.lowercase()
        arcSearchCache[key]?.let { (at, arcs) -> if (at.isAfter(now().minus(SEARCH_TTL))) return Result.Success(arcs) }
        return when (val found = comicVine.searchStoryArcs(name)) {
            is Result.Failure -> found

            is Result.Success -> {
                val arcs = found.value.mapNotNull(ComicVineMapper::asStoryArcRef).distinctBy { it.id }.sortedBy { it.name.lowercase() }
                if (arcSearchCache.size >= MAX_CACHED_SEARCHES) arcSearchCache.clear()
                arcSearchCache[key] = now() to arcs
                Result.Success(arcs)
            }
        }
    }

    private suspend fun readRow(id: ComicBookId): Row? = db.transaction {
        prepare(
            "$ROW_COLUMNS from integration_issue_details where source = ? and issue_id = ?",
            source.value,
            id.value,
        ).querySingle(::asRow)
    }

    private suspend fun store(
        id: ComicBookId,
        details: IssueDetails,
    ): IssueDetails {
        val arcs = details.storyArcs?.let { json.encodeToString(arcRefs, it.map(CatalogSearchMapper::asStoryArcRefDto)) }
        val characters = details.characters?.let { json.encodeToString(characterRefs, it.map(ComicBookMapper::asCharacterRefDto)) }
        db.transaction { upsert(id, details.summary, arcs, characters) }
        return details
    }

    private fun Connection.upsert(
        id: ComicBookId,
        summary: String?,
        arcs: String?,
        characters: String?,
    ) {
        prepare(
            """
            insert into integration_issue_details (source, issue_id, summary, story_arcs, characters, fetched_at)
            values (?, ?, ?, cast(? as jsonb), cast(? as jsonb), ?)
            on conflict (source, issue_id) do update
                set summary = excluded.summary, story_arcs = excluded.story_arcs, characters = excluded.characters, fetched_at = excluded.fetched_at
            """.trimIndent(),
            source.value,
            id.value,
            summary,
            arcs,
            characters,
            now(),
        ).update()
    }

    private fun asRow(rs: ResultSet) = Row(
        rs.getLong("issue_id"),
        rs.getString("summary"),
        rs.getString("story_arcs"),
        rs.getString("characters"),
        rs.instant("fetched_at")!!,
    )

    private inner class Row(
        val issueId: Long,
        summary: String?,
        arcsJson: String?,
        charactersJson: String?,
        val fetchedAt: Instant,
    ) {
        val details = IssueDetails(
            summary,
            arcsJson?.let { json.decodeFromString(arcRefs, it).map(CatalogSearchMapper::asStoryArcRef) },
            charactersJson?.let { json.decodeFromString(characterRefs, it).map(ComicBookMapper::asCharacterRef) },
        )

        /** New issues gain summaries and arcs in the weeks after release, so look them up again sooner. */
        fun isFresh(comicBook: ComicBook): Boolean {
            val released = comicBook.storeDate ?: comicBook.coverDate
            val recent = released == null || Duration.between(Instant.ofEpochSecond(released.epochDay * SECONDS_PER_DAY), now()).toDays() < RECENT_DAYS
            val ttl = when {
                !details.hasSummary && !details.hasStoryArcs && !details.hasCharacters -> NOTHING_TTL
                recent -> RECENT_ISSUE_TTL
                else -> ISSUE_TTL
            }
            return fetchedAt.isAfter(now().minus(ttl))
        }
    }

    private companion object {
        const val ROW_COLUMNS = "select issue_id, summary, story_arcs::text as story_arcs, characters::text as characters, fetched_at"

        /** ComicVine has nothing for the issue: no summary, arcs or characters, but looked up all the same. */
        val NOTHING = IssueDetails(characters = emptyList())

        val RECENT_ISSUE_TTL: Duration = Duration.ofDays(7)
        val ISSUE_TTL: Duration = Duration.ofDays(90)

        /** ComicVine had nothing: check again sooner, since its volunteers fill issues in over time. */
        val NOTHING_TTL: Duration = Duration.ofDays(14)
        val ARC_TTL: Duration = Duration.ofDays(30)
        val SEARCH_TTL: Duration = Duration.ofHours(12)
        const val RECENT_DAYS = 90
        const val SECONDS_PER_DAY = 86_400L
        const val MIN_SEARCH_LENGTH = 2
        const val MAX_CACHED_SEARCHES = 500
    }
}
