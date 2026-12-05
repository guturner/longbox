package com.guturner.longbox.domain.sorting.constants

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry

enum class ComicBookCollectionSort {
    /** Grouped by series (sort name, then start year), then issue number. The default. */
    SERIES_THEN_ISSUE,
    RELEASE_DATE_NEWEST,
    RECENTLY_ADDED,
    ;

    val comparator: Comparator<ComicBookCollectionEntry>
        get() = when (this) {
            SERIES_THEN_ISSUE -> compareBy<ComicBookCollectionEntry> { it.state != ComicBookCollectionEntryLifecycleState.IN_STACK }
                .thenBy(nullsLast()) { it.comicBook?.series?.sortName?.lowercase() }
                .thenBy(nullsLast()) { it.comicBook?.series?.yearBegan }
                .thenBy(nullsLast()) { it.comicBook?.issueNumber }
                .thenBy { it.addedAtEpochMillis }

            // Undated entries sort last.
            RELEASE_DATE_NEWEST -> compareBy<ComicBookCollectionEntry, CalendarDate?>(nullsLast(reverseOrder())) {
                it.comicBook?.storeDate ?: it.comicBook?.coverDate
            }.thenByDescending { it.addedAtEpochMillis }

            RECENTLY_ADDED -> compareByDescending { it.addedAtEpochMillis }
        }
}
