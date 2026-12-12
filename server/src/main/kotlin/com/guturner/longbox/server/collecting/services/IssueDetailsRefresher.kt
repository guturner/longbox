package com.guturner.longbox.server.collecting.services

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.usecases.EnrichComicBooksUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * Fills in summaries and story arcs for collected comics in the background (FEAT-45), so the library shows
 * ComicVine's without anyone opening each comic. Lookups are [pause] apart, which keeps them inside a share of
 * ComicVine's hourly budget and leaves the rest for comics being opened. Metron's details come with its issues,
 * so it's never asked.
 */
class IssueDetailsRefresher(
    private val enrich: EnrichComicBooksUseCase,
    private val collectedComicBooks: suspend () -> List<ComicBook>,
    private val pause: Duration,
    private val idle: Duration = 30.minutes,
    private val sleep: suspend (Duration) -> Unit = { delay(it) },
) {
    private val log = LoggerFactory.getLogger(IssueDetailsRefresher::class.java)

    /** Looks up every collected comic a provider hasn't yet, and answers how many it looked up. */
    suspend fun refreshOnce(): Int {
        val comics = collectedComicBooks()
        var lookedUp = 0
        for (provider in enrich.providers) {
            for (comic in enrich.notLookedUp(provider, comics)) {
                val found = provider.findIssueDetails(comic)
                if (found is Result.Failure) {
                    // Spent budget or rejected keys: leave this provider until the next pass. Anything else is one bad issue.
                    if (found.error is ApplicationError.RateLimited || found.error == ApplicationError.Unauthorized) {
                        log.info("{} details paused: {}", provider.source, found.error)
                        break
                    }
                } else {
                    lookedUp++
                }
                sleep(pause)
            }
        }
        return lookedUp
    }

    fun start(scope: CoroutineScope): Job = scope.launch {
        while (isActive) {
            val lookedUp = runCatching { refreshOnce() }.onFailure { log.warn("Issue details refresh failed", it) }.getOrDefault(0)
            if (lookedUp > 0) log.info("Looked up details for {} comics", lookedUp)
            sleep(idle)
        }
    }
}
