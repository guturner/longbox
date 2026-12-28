package com.guturner.longbox.domain

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.IssueDetailsRepository
import com.guturner.longbox.domain.collecting.repositories.StoryArcCatalogRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.scanning.repositories.ComicBookBarcodeRepository

class FakeComicBookBarcodeRepository(private val byCode: Map<String, ComicBook>) : ComicBookBarcodeRepository {
    val queried = mutableListOf<String>()

    override suspend fun findComicBookByBarcode(barcode: String): Result<ComicBook?> {
        queried += barcode
        return Result.Success(byCode[barcode])
    }
}

/** One provider of summaries and arcs: [known] is its cache, [lookups] what asking it finds (FEAT-45). */
class FakeIssueDetailsRepository(override val source: IntegrationId) : IssueDetailsRepository {
    val known = mutableMapOf<ComicBookId, IssueDetails>()
    val lookups = mutableMapOf<ComicBookId, IssueDetails>()
    val lookedUp = mutableListOf<ComicBookId>()
    var failure: ApplicationError? = null

    override suspend fun cachedIssueDetails(comicBooks: Collection<ComicBook>): Map<ComicBookId, IssueDetails> =
        known.filterKeys { id -> comicBooks.any { it.id == id } }

    override suspend fun findIssueDetails(comicBook: ComicBook): Result<IssueDetails> {
        lookedUp += comicBook.id
        failure?.let { return Result.Failure(it) }
        return Result.Success(known[comicBook.id] ?: lookups[comicBook.id] ?: IssueDetails.NONE)
    }
}

/** One catalog's arcs in memory; set [failure] to make every call fail. */
class FakeStoryArcCatalogRepository(override val source: IntegrationId) : StoryArcCatalogRepository {
    val arcs = mutableListOf<StoryArc>()
    val searches = mutableListOf<String>()
    var failure: ApplicationError? = null

    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> {
        failure?.let { return Result.Failure(it) }
        return arcs.firstOrNull { it.id == id }?.let { Result.Success(it) } ?: Result.Failure(ApplicationError.NotFound)
    }

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> {
        searches += query
        failure?.let { return Result.Failure(it) }
        return Result.Success(arcs.filter { it.name.contains(query, ignoreCase = true) }.map { StoryArcRef(it.id, it.name) })
    }
}
