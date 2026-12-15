package com.guturner.longbox.server

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCrossReferenceRepository
import com.guturner.longbox.domain.collecting.repositories.IssueDetailsRepository
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.collecting.usecases.EnrichComicBooksUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId

/** A catalog's arcs as one story arc catalog, the way Metron's cache is one in production (FEAT-45). */
class StoryArcCatalogOf(
    private val catalog: ComicBookCatalogRepository? = null,
    private val search: ComicBookCatalogSearchRepository? = null,
    override val source: IntegrationId = IntegrationId.METRON,
) : StoryArcCatalogRepository {
    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> = catalog?.findStoryArcById(id) ?: Result.Failure(ApplicationError.NotFound)

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> = search?.searchStoryArcs(query) ?: Result.Success(emptyList())
}

/**
 * A provider of summaries, arcs and characters. With [catalogsOwn], it answers with each comic's own (as Metron does);
 * otherwise from [known] (its cache) and [lookups] (what asking it finds). Set [failure] to make lookups fail.
 */
class MockIssueDetailsRepository(
    override val source: IntegrationId = IntegrationId.COMICVINE,
    private val catalogsOwn: Boolean = false,
) : IssueDetailsRepository {
    val known = mutableMapOf<ComicBookId, IssueDetails>()
    val lookups = mutableMapOf<ComicBookId, IssueDetails>()
    val lookedUp = mutableListOf<ComicBookId>()
    var failure: ApplicationError? = null

    override suspend fun cachedIssueDetails(comicBooks: Collection<ComicBook>): Map<ComicBookId, IssueDetails> = if (catalogsOwn) {
        comicBooks.associate { it.id to IssueDetails(it.summary, it.storyArcs, it.characters) }
    } else {
        known.filterKeys { id -> comicBooks.any { it.id == id } }
    }

    override suspend fun findIssueDetails(comicBook: ComicBook): Result<IssueDetails> {
        // As Metron does, an issue cached before FEAT-49 is fetched again for its characters.
        if (catalogsOwn) {
            if (comicBook.characters == null) lookedUp += comicBook.id
            return Result.Success(IssueDetails(comicBook.summary, comicBook.storyArcs, comicBook.characters.orEmpty()))
        }
        lookedUp += comicBook.id
        failure?.let { return Result.Failure(it) }
        known[comicBook.id]?.let { return Result.Success(it) }
        val found = lookups[comicBook.id] ?: IssueDetails.NONE
        known[comicBook.id] = found
        return Result.Success(found)
    }
}

/** Each comic keeps the catalog's own summary and arcs, as with no integrations.yml. */
fun catalogsOwnDetails() = MockIssueDetailsRepository(IntegrationId.METRON, catalogsOwn = true).let { EnrichComicBooksUseCase(listOf(it), listOf(it)) }

/** Other catalogs' ids for arcs, from [arcs]; set [failure] to make every lookup fail. */
class MockCrossReferences : ComicBookCrossReferenceRepository {
    val issues = mutableMapOf<Pair<ComicBookId, IntegrationId>, Long>()
    val arcs = mutableMapOf<Pair<StoryArcId, IntegrationId>, StoryArcId>()
    val asked = mutableListOf<StoryArcId>()
    var failure: ApplicationError? = null

    override suspend fun findComicBookIdIn(
        id: ComicBookId,
        target: IntegrationId,
    ): Result<Long?> = failure?.let { Result.Failure(it) } ?: Result.Success(issues[id to target])

    override suspend fun findStoryArcIdIn(
        id: StoryArcId,
        target: IntegrationId,
    ): Result<StoryArcId?> {
        asked += id
        return failure?.let { Result.Failure(it) } ?: Result.Success(arcs[id to target])
    }
}
