package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField

/** Up to [MAX_LEVELS] explicit sort levels, applied left-to-right as tie-breakers. */
data class ComicBookCollectionSortSpec(val levels: List<ComicBookCollectionSortLevel> = emptyList()) {

    /** At most [MAX_LEVELS] levels, each on a different field. */
    val isValid: Boolean get() = levels.size <= MAX_LEVELS && levels.distinctBy { it.field }.size == levels.size

    /**
     * The order of the levels, with [aliases] for sorting by arc alias (FEAT-46); null when there are none. Title and
     * issue number aliases come with each comic (FEAT-48).
     */
    fun comparator(aliases: StoryArcAliases = StoryArcAliases.NONE): Comparator<ComicBookCollectionEntry>? {
        if (levels.isEmpty()) return null
        var comp: Comparator<ComicBookCollectionEntry>? = null
        for (level in levels) {
            val c = level.field.entryComparator(level.ascending, aliases)
            comp = if (comp == null) c else comp.then(c)
        }
        return comp
    }

    companion object {
        const val MAX_LEVELS = 3
    }
}

/**
 * Missing values (e.g. a scan the catalog hasn't resolved yet) sort last in *both* directions;
 * [ascending] only orders the entries that have a value.
 */
private fun <T : Comparable<T>> nullsLastComparator(
    ascending: Boolean,
    extract: (ComicBookCollectionEntry) -> T?,
): Comparator<ComicBookCollectionEntry> = Comparator { a, b ->
    val av = extract(a)
    val bv = extract(b)
    when {
        av == null && bv == null -> 0
        av == null -> 1
        bv == null -> -1
        ascending -> av.compareTo(bv)
        else -> bv.compareTo(av)
    }
}

private fun ComicBookCollectionSortField.entryComparator(
    ascending: Boolean,
    aliases: StoryArcAliases,
): Comparator<ComicBookCollectionEntry> = when (this) {
    ComicBookCollectionSortField.TITLE -> nullsLastComparator(ascending) { it.comicBook?.series?.sortName?.lowercase() }
    ComicBookCollectionSortField.TITLE_ALIAS -> nullsLastComparator(ascending) { it.aliasedTitle?.lowercase() }
    ComicBookCollectionSortField.ISSUE_NUMBER -> nullsLastComparator(ascending) { it.comicBook?.issueNumber }
    ComicBookCollectionSortField.ISSUE_NUMBER_ALIAS -> nullsLastComparator(ascending) { it.aliasedIssueNumber }
    ComicBookCollectionSortField.WRITER -> nullsLastComparator(ascending) { it.comicBook?.writers?.firstOrNull()?.name?.lowercase() }
    ComicBookCollectionSortField.ARTIST -> nullsLastComparator(ascending) { it.comicBook?.artists?.firstOrNull()?.name?.lowercase() }
    ComicBookCollectionSortField.EVENT -> nullsLastComparator(ascending) { it.comicBook?.storyArcs?.firstOrNull()?.name?.lowercase() }
    ComicBookCollectionSortField.EVENT_ALIAS -> nullsLastComparator(ascending) { aliases.sortNameOf(it)?.lowercase() }
    ComicBookCollectionSortField.PUBLISHER -> nullsLastComparator(ascending) { it.comicBook?.publisher?.name?.lowercase() }
    ComicBookCollectionSortField.COVER -> nullsLastComparator(ascending) { it.comicBook?.coverA?.name?.lowercase() }
    ComicBookCollectionSortField.RELEASE_DATE -> nullsLastComparator(ascending) { it.comicBook?.storeDate }
    ComicBookCollectionSortField.COVER_DATE -> nullsLastComparator(ascending) { it.comicBook?.coverDate }
}
