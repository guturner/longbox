package com.guturner.longbox.domain.pulling.entities

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result

/**
 * A week's releases as they stream in, one publisher at a time, so a cold week shows covers
 * as each publisher arrives instead of waiting on, and timing out behind, the slowest one.
 */
data class WeeklyReleases(
    /** Everything loaded so far, in [RELEASE_ORDER]. */
    val comicBooks: List<ComicBook> = emptyList(),
    /** Publishers that have answered. */
    val loaded: Set<String> = emptySet(),
    /** Publishers still in flight. */
    val pending: Set<String> = emptySet(),
    /** Publishers whose request failed, so they can be retried on their own. */
    val failures: Map<String, ApplicationError> = emptyMap(),
) {
    val isComplete: Boolean get() = pending.isEmpty()

    /** Folds one publisher's answer in. */
    fun record(
        publisher: String,
        result: Result<List<ComicBook>>,
    ): WeeklyReleases = when (result) {
        is Result.Success -> copy(
            comicBooks = (comicBooks + result.value.filter { it.publisher.name == publisher })
                .distinctBy { it.id }
                .sortedWith(RELEASE_ORDER),
            loaded = loaded + publisher,
            pending = pending - publisher,
            failures = failures - publisher,
        )

        is Result.Failure -> copy(pending = pending - publisher, failures = failures + (publisher to result.error))
    }

    companion object {
        /** Publisher, then series, then issue: the order a shop's new-release wall is in. */
        val RELEASE_ORDER: Comparator<ComicBook> =
            compareBy<ComicBook> { it.publisher.name }.thenBy { it.series.sortName }.thenBy { it.issueNumber }
    }
}
