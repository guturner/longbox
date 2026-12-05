package com.guturner.longbox.domain.pulling.usecases

import com.guturner.longbox.domain.collecting.entities.Clock
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.map
import com.guturner.longbox.domain.pulling.constants.DEFAULT_PULL_LIST_PUBLISHERS
import com.guturner.longbox.domain.pulling.entities.ComicBookReleaseWeek

class LookupWeeklyPullListUseCase(
    private val comicBookCatalogRepository: ComicBookCatalogRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(
        week: ComicBookReleaseWeek = ComicBookReleaseWeek.containing(clock.today()),
        publishers: Set<String> = DEFAULT_PULL_LIST_PUBLISHERS,
    ): Result<List<ComicBook>> = comicBookCatalogRepository.findComicBookReleasesInRange(
        from = week.start,
        to = week.end,
        publisherNames = publishers,
    ).map { comics ->
        comics
            .filter { publishers.isEmpty() || it.publisher.name in publishers }
            .sortedWith(compareBy<ComicBook> { it.publisher.name }.thenBy { it.series.sortName }.thenBy { it.issueNumber })
    }
}
