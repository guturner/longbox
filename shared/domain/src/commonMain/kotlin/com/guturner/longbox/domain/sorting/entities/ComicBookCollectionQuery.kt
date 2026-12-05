package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSort

data class ComicBookCollectionQuery(
    val filter: ComicBookCollectionQueryFilter = ComicBookCollectionQueryFilter(),
    val sort: ComicBookCollectionSort = ComicBookCollectionSort.SERIES_THEN_ISSUE,
)

/** One selectable filter value, with how many collection entries it would match. */
data class Facet<K>(
    val key: K,
    val label: String,
    val count: Int,
)

data class ComicBookCollectionFacets(
    val series: List<Facet<ComicBookSeriesId>>,
    val publishers: List<Facet<PublisherId>>,
    val writers: List<Facet<ComicBookCreatorId>>,
    val artists: List<Facet<ComicBookCreatorId>>,
    val storyArcs: List<Facet<StoryArcId>>,
) {
    companion object {
        val EMPTY = ComicBookCollectionFacets(series = emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        fun from(entries: List<ComicBookCollectionEntry>): ComicBookCollectionFacets {
            val comics = entries.mapNotNull { it.comicBook }
            return ComicBookCollectionFacets(
                series = comics.facet({ it.series.id }, { it.series.displayName }),
                publishers = comics.facet({ it.publisher.id }, { it.publisher.name }),
                writers = comics.flatMap { it.writers.distinct() }.facet({ it.id }, { it.name }),
                artists = comics.flatMap { it.artists.distinct() }.facet({ it.id }, { it.name }),
                storyArcs = comics.flatMap { it.storyArcs.distinct() }.facet({ it.id }, { it.name }),
            )
        }

        private fun <T, K> List<T>.facet(
            key: (T) -> K,
            label: (T) -> String,
        ): List<Facet<K>> = groupBy(key)
            .map { (k, items) -> Facet(k, label(items.first()), items.size) }
            .sortedWith(compareByDescending<Facet<K>> { it.count }.thenBy { it.label.lowercase() })
    }
}
