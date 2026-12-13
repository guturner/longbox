package com.guturner.longbox.presentation.sorting.timeline

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases

/**
 * The library's scroll timeline (FEAT-43): what the top sort level files each comic in view under, so the scroll bar
 * can show where the grid is and jump where the user drags. Names read as letters (A to Z) to jump between; issue
 * numbers and dates read as a range from the first comic to the last (#5 to #297).
 */
data class CollectionTimeline(
    val field: ComicBookCollectionSortField,
    /** One per comic in view, in grid order; null for a comic without a value (an unresolved scan, filed last). */
    val labels: List<String?>,
) {
    enum class Style { LETTERS, RANGE }

    /** A letter, with the first comic in view filed under it. */
    data class Section(
        val label: String,
        val index: Int,
    )

    val style: Style = when (field) {
        ComicBookCollectionSortField.ISSUE_NUMBER,
        ComicBookCollectionSortField.RELEASE_DATE,
        ComicBookCollectionSortField.COVER_DATE,
        -> Style.RANGE

        else -> Style.LETTERS
    }

    /** Each label in view, in grid order, with its first comic: the letters a drag jumps between. */
    val sections: List<Section> = buildList {
        val seen = mutableSetOf<String>()
        labels.forEachIndexed { index, label ->
            if (label != null && seen.add(label)) add(Section(label, index))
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
        val label = labelAt(index) ?: return null
        return sections.indexOfFirst { it.label == label }.takeIf { it >= 0 }
    }

    /** Where section [ordinal] ends (exclusive): the next section's first comic, or after the last labelled comic. */
    fun endOf(ordinal: Int): Int = sections.getOrNull(ordinal + 1)?.index ?: (labels.indexOfLast { it != null } + 1)

    companion object {
        /**
         * The timeline of [entries], in the order they show, by the first level of [sort]; null when nothing is
         * sorted by the user (there's no level to read) or there's nothing to show.
         */
        fun of(
            entries: List<ComicBookCollectionEntry>,
            sort: ComicBookCollectionSortSpec?,
            aliases: StoryArcAliases = StoryArcAliases.NONE,
        ): CollectionTimeline? {
            val field = sort?.levels?.firstOrNull()?.field ?: return null
            if (entries.isEmpty()) return null
            return CollectionTimeline(field, entries.map { labelOf(it, field, aliases) })
        }

        /** What [entry] is filed under by [field]: an initial, an issue number or a year. */
        internal fun labelOf(
            entry: ComicBookCollectionEntry,
            field: ComicBookCollectionSortField,
            aliases: StoryArcAliases,
        ): String? {
            val comic = entry.comicBook ?: return null
            return when (field) {
                ComicBookCollectionSortField.TITLE -> initialOf(comic.series.sortName)
                ComicBookCollectionSortField.ISSUE_NUMBER -> comic.issueNumber.raw.trim().ifEmpty { null }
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
