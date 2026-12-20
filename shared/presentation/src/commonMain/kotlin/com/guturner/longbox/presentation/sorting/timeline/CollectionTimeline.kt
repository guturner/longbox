package com.guturner.longbox.presentation.sorting.timeline

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSort
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases

/**
 * The library's scroll timeline (FEAT-43): what the top sort level files each comic in view under, so the scroll bar
 * can show where the grid is and jump where the user drags. Names read as letters (A to Z) to jump between; issue
 * numbers and dates read as a range from the first comic to the last (#5 to #297). With no sort of the user's own (as
 * on Show All Comics by default) it reads the library's order instead: series by letter, or dates by year.
 */
data class CollectionTimeline(
    /** The sort level it reads; null when it reads the library's own order rather than one of the user's levels. */
    val field: ComicBookCollectionSortField?,
    /** One per comic in view, in grid order; null for a comic without a value (an unresolved scan, filed last). */
    val labels: List<String?>,
    val style: Style = styleOf(field),
) {
    enum class Style { LETTERS, RANGE }

    /** A run of comics in a row filed under one label: the comics [index] up to [end] (exclusive). */
    data class Section(
        val label: String,
        val index: Int,
        val end: Int,
    )

    /**
     * The runs of comics under one label, in grid order: the scroll bar's segments. A label can come round again
     * (Show All Comics files loose comics before boxed ones, each A to Z), and each run is its own segment.
     */
    val sections: List<Section> = buildList {
        var start = 0
        while (start < labels.size) {
            val label = labels[start]
            var end = start + 1
            while (end < labels.size && labels[end] == label) end++
            if (label != null) add(Section(label, start, end))
            start = end
        }
    }

    /** The range's top end: the first comic with a value. */
    val first: String? get() = labels.firstOrNull { it != null }

    /** The range's bottom end: the last comic with a value. */
    val last: String? get() = labels.lastOrNull { it != null }

    /** What the comic at [index] is filed under; null past the end or for a comic without a value. */
    fun labelAt(index: Int): String? = labels.getOrNull(index)

    /**
     * Which of the [sections] the comic at [index] is in (its position in the list), as the scroll bar's segment; null
     * for a comic without a value or past the end.
     */
    fun sectionAt(index: Int): Int? {
        if (labelAt(index) == null) return null
        // The last run starting at or before [index]; runs are in order, so a binary search finds it.
        val found = sections.binarySearch { it.index.compareTo(index) }
        return if (found >= 0) found else (-found - 2).takeIf { it >= 0 && index < sections[it].end }
    }

    /** Where section [ordinal] ends (exclusive). */
    fun endOf(ordinal: Int): Int = sections.getOrNull(ordinal)?.end ?: 0

    companion object {
        /** Names read as letters; issue numbers and dates, and the library's own order without a field, as a range. */
        fun styleOf(field: ComicBookCollectionSortField?): Style = when (field) {
            ComicBookCollectionSortField.ISSUE_NUMBER,
            ComicBookCollectionSortField.ISSUE_NUMBER_ALIAS,
            ComicBookCollectionSortField.RELEASE_DATE,
            ComicBookCollectionSortField.COVER_DATE,
            null,
            -> Style.RANGE

            else -> Style.LETTERS
        }

        /**
         * The timeline of [entries], in the order they show: by the first level of [sort] when the user has one, else
         * by [librarySort], the order Show All Comics (and a container without its own order) falls back on. Null when
         * there's nothing to show.
         */
        fun of(
            entries: List<ComicBookCollectionEntry>,
            sort: ComicBookCollectionSortSpec?,
            librarySort: ComicBookCollectionSort = ComicBookCollectionSort.SERIES_THEN_ISSUE,
            aliases: StoryArcAliases = StoryArcAliases.NONE,
        ): CollectionTimeline? {
            if (entries.isEmpty()) return null
            val field = sort?.levels?.firstOrNull()?.field ?: return ofLibrarySort(entries, librarySort)
            return CollectionTimeline(field, entries.map { labelOf(it, field, aliases) })
        }

        /** By the library's own order: series by letter, release dates by year, or when comics were added by month. */
        internal fun ofLibrarySort(
            entries: List<ComicBookCollectionEntry>,
            librarySort: ComicBookCollectionSort,
        ): CollectionTimeline = when (librarySort) {
            ComicBookCollectionSort.SERIES_THEN_ISSUE ->
                CollectionTimeline(ComicBookCollectionSortField.TITLE, entries.map { labelOf(it, ComicBookCollectionSortField.TITLE, StoryArcAliases.NONE) })

            // Undated comics sort last there, as here.
            ComicBookCollectionSort.RELEASE_DATE_NEWEST ->
                CollectionTimeline(
                    ComicBookCollectionSortField.RELEASE_DATE,
                    entries.map { (it.comicBook?.storeDate ?: it.comicBook?.coverDate)?.year?.toString() },
                )

            ComicBookCollectionSort.RECENTLY_ADDED -> CollectionTimeline(null, entries.map { addedMonthOf(it.addedAtEpochMillis) })
        }

        /** The month a comic was added, as "Dec 2026" (UTC). */
        internal fun addedMonthOf(epochMillis: Long): String {
            val date = CalendarDate.ofEpochDay(epochMillis.floorDiv(MILLIS_PER_DAY))
            return "${MONTHS[date.month - 1]} ${date.year}"
        }

        private const val MILLIS_PER_DAY = 86_400_000L
        private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

        /** What [entry] is filed under by [field]: an initial, an issue number or a year, by its aliases for the alias fields. */
        internal fun labelOf(
            entry: ComicBookCollectionEntry,
            field: ComicBookCollectionSortField,
            aliases: StoryArcAliases,
        ): String? {
            val comic = entry.comicBook ?: return null
            return when (field) {
                ComicBookCollectionSortField.TITLE -> initialOf(comic.series.sortName)
                ComicBookCollectionSortField.TITLE_ALIAS -> entry.aliasedTitle?.let(::initialOf)
                ComicBookCollectionSortField.ISSUE_NUMBER -> comic.issueNumber.raw.trim().ifEmpty { null }
                ComicBookCollectionSortField.ISSUE_NUMBER_ALIAS -> entry.aliasedIssueNumber?.raw?.trim()?.ifEmpty { null }
                ComicBookCollectionSortField.WRITER -> comic.writers.firstOrNull()?.name?.let(::initialOf)
                ComicBookCollectionSortField.ARTIST -> comic.artists.firstOrNull()?.name?.let(::initialOf)
                ComicBookCollectionSortField.EVENT -> comic.storyArcs.firstOrNull()?.name?.let(::initialOf)
                ComicBookCollectionSortField.EVENT_ALIAS -> aliases.sortNameOf(entry)?.let(::initialOf)
                ComicBookCollectionSortField.PUBLISHER -> initialOf(comic.publisher.name)
                ComicBookCollectionSortField.COVER -> initialOf(comic.coverA.name)
                ComicBookCollectionSortField.RELEASE_DATE -> comic.storeDate?.year?.toString()
                ComicBookCollectionSortField.COVER_DATE -> comic.coverDate?.year?.toString()
            }
        }

        /** A name's first letter, capitalized; names starting with a digit or symbol file under "#". */
        internal fun initialOf(name: String): String? {
            val first = name.trim().firstOrNull() ?: return null
            return if (first.isLetter()) first.uppercase() else "#"
        }
    }
}
