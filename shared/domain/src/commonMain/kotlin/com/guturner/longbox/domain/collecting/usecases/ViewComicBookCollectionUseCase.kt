package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBookCollection
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionFacets
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class ViewComicBookCollectionUseCase(private val comicBookCollectionRepository: ComicBookCollectionRepository) {
    operator fun invoke(query: Flow<ComicBookCollectionQuery>): Flow<ComicBookCollection> =
        combine(comicBookCollectionRepository.observeComicBookCollectionEntries(), query) { entries, q ->
            // When browsing a specific container, scope facets to that container so search
            // suggestions and filter chips only reflect what's actually in the container.
            // Otherwise facets span the whole collection (normal library browse behaviour).
            val facetSource = if (q.filter.containerIds.isNotEmpty()) {
                entries.filter { it.containerId in q.filter.containerIds }
            } else {
                entries
            }

            ComicBookCollection(
                entries = entries.filter(q.filter::matches).sortedWith(q.sort.comparator),
                facets = ComicBookCollectionFacets.from(facetSource),
                totalInCollection = entries.size,
            )
        }
}
