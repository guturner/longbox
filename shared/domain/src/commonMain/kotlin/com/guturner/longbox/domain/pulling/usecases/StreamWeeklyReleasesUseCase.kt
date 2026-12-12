package com.guturner.longbox.domain.pulling.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek
import com.guturner.longbox.domain.pulling.entities.WeeklyReleases
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Loads a week's releases one publisher per request, a few at a time, emitting a [WeeklyReleases]
 * snapshot after each answer. One request for every publisher used to outlast the client's
 * timeout on a cold week; one publisher per request stays well inside it, and covers show as they land.
 */
class StreamWeeklyReleasesUseCase(
    private val comicBookCatalogRepository: ComicBookCatalogRepository,
    /** Kept small: every request becomes Metron calls, and Metron allows about 20 a minute. */
    private val maxConcurrentRequests: Int = DEFAULT_CONCURRENT_REQUESTS,
) {
    /**
     * Requests [publishers] in the order given (put the ones on screen first), on top of [seed], which a
     * retry passes so already-loaded publishers stay put. The flow completes once every publisher has answered.
     */
    operator fun invoke(
        week: ComicBookReleaseWeek,
        publishers: List<String>,
        seed: WeeklyReleases = WeeklyReleases(),
    ): Flow<WeeklyReleases> = channelFlow {
        val requested = publishers.distinct()
        val lock = Mutex()
        var current = seed.copy(pending = seed.pending + requested, failures = seed.failures - requested.toSet())
        send(current)
        val permits = Semaphore(maxConcurrentRequests)
        requested.forEach { publisher ->
            launch {
                permits.withPermit {
                    val result = comicBookCatalogRepository.findComicBookReleasesInRange(week.start, week.end, setOf(publisher))
                    lock.withLock {
                        current = current.record(publisher, result)
                        send(current)
                    }
                }
            }
        }
    }

    private companion object {
        const val DEFAULT_CONCURRENT_REQUESTS = 3
    }
}
