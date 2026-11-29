package com.guturner.longbox.domain.library

import com.guturner.longbox.domain.model.CalendarDate
import com.guturner.longbox.domain.model.CollectionEntry
import com.guturner.longbox.domain.model.ContainerId
import com.guturner.longbox.domain.model.CreatorId
import com.guturner.longbox.domain.model.EntryState
import com.guturner.longbox.domain.model.PublisherId
import com.guturner.longbox.domain.model.SeriesId
import com.guturner.longbox.domain.model.StoryArcId

/**
 * Library filters combine with AND across dimensions and OR within one dimension
 * (e.g. writer = King OR Taylor, AND event = Absolute Power).
 */
data class LibraryFilter(
    val text: String = "",
    val seriesIds: Set<SeriesId> = emptySet(),
    val publisherIds: Set<PublisherId> = emptySet(),
    val writerIds: Set<CreatorId> = emptySet(),
    val artistIds: Set<CreatorId> = emptySet(),
    val storyArcIds: Set<StoryArcId> = emptySet(),
    val containerIds: Set<ContainerId> = emptySet(),
) {
    val isEmpty: Boolean
        get() = text.isBlank() && seriesIds.isEmpty() && publisherIds.isEmpty() &&
            writerIds.isEmpty() && artistIds.isEmpty() && storyArcIds.isEmpty() &&
            containerIds.isEmpty()

    fun matches(entry: CollectionEntry): Boolean {
        if (containerIds.isNotEmpty() && entry.containerId !in containerIds) return false

        val comic = entry.comic
            ?: return if (containerIds.isNotEmpty()) {
                // Entry already passed the container check above (containerId is in containerIds).
                // Show pending/local entries in the viewed container even before metadata resolves.
                true
            } else {
                isEmpty || (text.isNotBlank() && entry.scannedCode.contains(text.trim()))
            }

        if (seriesIds.isNotEmpty() && comic.series.id !in seriesIds) return false
        if (publisherIds.isNotEmpty() && comic.publisher.id !in publisherIds) return false
        if (writerIds.isNotEmpty() && comic.writers.none { it.id in writerIds }) return false
        if (artistIds.isNotEmpty() && comic.artists.none { it.id in artistIds }) return false
        if (storyArcIds.isNotEmpty() && comic.storyArcs.none { it.id in storyArcIds }) return false

        val needle = text.trim().lowercase()
        if (needle.isEmpty()) return true
        return sequenceOf(comic.displayTitle, comic.title.orEmpty(), comic.series.name)
            .plus(comic.credits.map { it.creator.name })
            .plus(comic.storyArcs.map { it.name })
            .any { it.lowercase().contains(needle) }
    }
}

enum class EntrySortField(val label: String) {
    TITLE("Title"),
    ISSUE_NUMBER("Issue Number"),
    WRITER("Writer"),
    ARTIST("Artist"),
    EVENT("Event / Arc"),
    PUBLISHER("Publisher"),
    COVER("Cover"),
    RELEASE_DATE("Release Date"),
    COVER_DATE("Cover Date"),
}

data class EntrySortLevel(val field: EntrySortField, val ascending: Boolean = true)

/** Up to 3 explicit sort levels, applied left-to-right as tie-breakers. */
data class EntrySortSpec(val levels: List<EntrySortLevel> = emptyList()) {
    fun comparator(): Comparator<CollectionEntry>? {
        if (levels.isEmpty()) return null
        var comp: Comparator<CollectionEntry>? = null
        for (level in levels) {
            val c = level.field.entryComparator(level.ascending)
            comp = if (comp == null) c else comp.then(c)
        }
        return comp
    }
}

private fun <T : Comparable<T>> nullsLastComparator(extract: (CollectionEntry) -> T?): Comparator<CollectionEntry> =
    Comparator { a, b ->
        val av = extract(a); val bv = extract(b)
        when {
            av == null && bv == null -> 0
            av == null -> 1
            bv == null -> -1
            else -> av.compareTo(bv)
        }
    }

private fun EntrySortField.entryComparator(ascending: Boolean): Comparator<CollectionEntry> {
    val base: Comparator<CollectionEntry> = when (this) {
        EntrySortField.TITLE -> nullsLastComparator { it.comic?.series?.sortName?.lowercase() }
        EntrySortField.ISSUE_NUMBER -> nullsLastComparator { it.comic?.number }
        EntrySortField.WRITER -> nullsLastComparator { it.comic?.writers?.firstOrNull()?.name?.lowercase() }
        EntrySortField.ARTIST -> nullsLastComparator { it.comic?.artists?.firstOrNull()?.name?.lowercase() }
        EntrySortField.EVENT -> nullsLastComparator { it.comic?.storyArcs?.firstOrNull()?.name?.lowercase() }
        EntrySortField.PUBLISHER -> nullsLastComparator { it.comic?.publisher?.name?.lowercase() }
        EntrySortField.COVER -> nullsLastComparator { it.comic?.coverA?.name?.lowercase() }
        EntrySortField.RELEASE_DATE -> nullsLastComparator { it.comic?.storeDate }
        EntrySortField.COVER_DATE -> nullsLastComparator { it.comic?.coverDate }
    }
    return if (ascending) base else base.reversed()
}

enum class LibrarySort {
    /** Grouped by series (sort name, then start year), then issue number. The default. */
    SERIES_THEN_ISSUE,
    RELEASE_DATE_NEWEST,
    RECENTLY_ADDED;

    val comparator: Comparator<CollectionEntry>
        get() = when (this) {
            SERIES_THEN_ISSUE -> compareBy<CollectionEntry> { it.state != EntryState.IN_STACK }
                .thenBy(nullsLast()) { it.comic?.series?.sortName?.lowercase() }
                .thenBy(nullsLast()) { it.comic?.series?.yearBegan }
                .thenBy(nullsLast()) { it.comic?.number }
                .thenBy { it.addedAtEpochMillis }
            // Undated entries sort last.
            RELEASE_DATE_NEWEST -> compareBy<CollectionEntry, CalendarDate?>(nullsLast(reverseOrder())) {
                it.comic?.storeDate ?: it.comic?.coverDate
            }.thenByDescending { it.addedAtEpochMillis }
            RECENTLY_ADDED -> compareByDescending { it.addedAtEpochMillis }
        }
}

data class LibraryQuery(
    val filter: LibraryFilter = LibraryFilter(),
    val sort: LibrarySort = LibrarySort.SERIES_THEN_ISSUE,
)

/** One selectable filter value, with how many collection entries it would match. */
data class Facet<K>(val key: K, val label: String, val count: Int)

data class LibraryFacets(
    val series: List<Facet<SeriesId>>,
    val publishers: List<Facet<PublisherId>>,
    val writers: List<Facet<CreatorId>>,
    val artists: List<Facet<CreatorId>>,
    val storyArcs: List<Facet<StoryArcId>>,
) {
    companion object {
        val EMPTY = LibraryFacets(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        fun from(entries: List<CollectionEntry>): LibraryFacets {
            val comics = entries.mapNotNull { it.comic }
            return LibraryFacets(
                series = comics.facet({ it.series.id }, { it.series.displayName }),
                publishers = comics.facet({ it.publisher.id }, { it.publisher.name }),
                writers = comics.flatMap { it.writers.distinct() }.facet({ it.id }, { it.name }),
                artists = comics.flatMap { it.artists.distinct() }.facet({ it.id }, { it.name }),
                storyArcs = comics.flatMap { it.storyArcs.distinct() }.facet({ it.id }, { it.name }),
            )
        }

        private fun <T, K> List<T>.facet(key: (T) -> K, label: (T) -> String): List<Facet<K>> =
            groupBy(key)
                .map { (k, items) -> Facet(k, label(items.first()), items.size) }
                .sortedWith(compareByDescending<Facet<K>> { it.count }.thenBy { it.label.lowercase() })
    }
}
