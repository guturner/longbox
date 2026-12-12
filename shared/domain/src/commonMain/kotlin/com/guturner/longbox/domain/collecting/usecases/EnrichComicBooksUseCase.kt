package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.collecting.repositories.IssueDetailsRepository
import com.guturner.longbox.domain.common.valueOrNull

/**
 * Gives comics their summary and story arcs from the providers `integrations.yml` lists for each; the first one
 * with an answer wins (FEAT-45). An empty list switches that detail off, so list the catalog itself (Metron) to
 * fall back to its own.
 */
class EnrichComicBooksUseCase(
    summaries: List<IssueDetailsRepository>,
    storyArcs: List<IssueDetailsRepository>,
) {
    private val summaryProviders = summaries
    private val storyArcProviders = storyArcs

    /** Every provider in either list, once each: what a background refresh keeps filled in. */
    val providers: List<IssueDetailsRepository> = (summaries + storyArcs).distinctBy { it.source }

    /** For lists: known details only, so no provider is called. A comic not looked up yet gets the next provider's. */
    suspend fun cached(comicBooks: List<ComicBook>): List<ComicBook> {
        if (comicBooks.isEmpty()) return comicBooks
        val known = providers.associate { it.source to it.cachedIssueDetails(comicBooks) }
        return comicBooks.map { comic -> comic.withDetails { provider -> known[provider.source]?.get(comic.id) } }
    }

    /** For one comic, such as its detail page: providers are asked in turn, and one that fails is skipped. */
    suspend fun fresh(comicBook: ComicBook): ComicBook {
        val answers = mutableMapOf<IssueDetailsRepository, IssueDetails?>()
        return comicBook.withDetails { provider ->
            if (provider in answers) answers[provider] else provider.findIssueDetails(comicBook).valueOrNull().also { answers[provider] = it }
        }
    }

    /** For a background refresh: the comics in [comicBooks] that [provider] hasn't looked up yet. */
    suspend fun notLookedUp(
        provider: IssueDetailsRepository,
        comicBooks: List<ComicBook>,
    ): List<ComicBook> {
        val known = provider.cachedIssueDetails(comicBooks)
        return comicBooks.filter { it.id !in known }
    }

    private suspend fun ComicBook.withDetails(details: suspend (IssueDetailsRepository) -> IssueDetails?): ComicBook {
        val summary = summaryProviders.firstAnswer(details) { it.hasSummary }?.summary
        val arcs = storyArcProviders.firstAnswer(details) { it.hasStoryArcs }?.storyArcs
        return copy(summary = summary, storyArcs = arcs.orEmpty())
    }

    private suspend fun List<IssueDetailsRepository>.firstAnswer(
        details: suspend (IssueDetailsRepository) -> IssueDetails?,
        answers: (IssueDetails) -> Boolean,
    ): IssueDetails? {
        for (provider in this) {
            val found = details(provider)
            if (found != null && answers(found)) return found
        }
        return null
    }
}
