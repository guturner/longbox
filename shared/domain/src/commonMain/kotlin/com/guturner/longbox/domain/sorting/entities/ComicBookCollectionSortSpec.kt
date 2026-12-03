package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField

/** Up to 3 explicit sort levels, applied left-to-right as tie-breakers. */
data class ComicBookCollectionSortSpec(val levels: List<ComicBookCollectionSortLevel> = emptyList()) {
    fun comparator(): Comparator<ComicBookCollectionEntry>? {
        if (levels.isEmpty()) return null
        var comp: Comparator<ComicBookCollectionEntry>? = null
        for (level in levels) {
            val c = level.field.entryComparator(level.ascending)
            comp = if (comp == null) c else comp.then(c)
        }
        return comp
    }
}

private fun <T : Comparable<T>> nullsLastComparator(extract: (ComicBookCollectionEntry) -> T?): Comparator<ComicBookCollectionEntry> =
    Comparator { a, b ->
        val av = extract(a); val bv = extract(b)
        when {
            av == null && bv == null -> 0
            av == null -> 1
            bv == null -> -1
            else -> av.compareTo(bv)
        }
    }

private fun ComicBookCollectionSortField.entryComparator(ascending: Boolean): Comparator<ComicBookCollectionEntry> {
    val base: Comparator<ComicBookCollectionEntry> = when (this) {
        ComicBookCollectionSortField.TITLE -> nullsLastComparator { it.comicBook?.series?.sortName?.lowercase() }
        ComicBookCollectionSortField.ISSUE_NUMBER -> nullsLastComparator { it.comicBook?.issueNumber }
        ComicBookCollectionSortField.WRITER -> nullsLastComparator { it.comicBook?.writers?.firstOrNull()?.name?.lowercase() }
        ComicBookCollectionSortField.ARTIST -> nullsLastComparator { it.comicBook?.artists?.firstOrNull()?.name?.lowercase() }
        ComicBookCollectionSortField.EVENT -> nullsLastComparator { it.comicBook?.storyArcs?.firstOrNull()?.name?.lowercase() }
        ComicBookCollectionSortField.PUBLISHER -> nullsLastComparator { it.comicBook?.publisher?.name?.lowercase() }
        ComicBookCollectionSortField.COVER -> nullsLastComparator { it.comicBook?.coverA?.name?.lowercase() }
        ComicBookCollectionSortField.RELEASE_DATE -> nullsLastComparator { it.comicBook?.storeDate }
        ComicBookCollectionSortField.COVER_DATE -> nullsLastComparator { it.comicBook?.coverDate }
    }
    return if (ascending) base else base.reversed()
}
