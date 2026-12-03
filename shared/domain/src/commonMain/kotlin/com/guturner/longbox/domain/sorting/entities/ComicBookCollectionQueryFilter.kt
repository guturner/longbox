package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import kotlin.collections.contains

/**
 * Comic Book Collection filters combine with AND across dimensions and OR within one dimension
 * (e.g. writer = King OR Taylor, AND event = Absolute Power).
 */
data class ComicBookCollectionQueryFilter(
    val text: String = "",
    val seriesIds: Set<ComicBookSeriesId> = emptySet(),
    val publisherIds: Set<PublisherId> = emptySet(),
    val writerIds: Set<ComicBookCreatorId> = emptySet(),
    val artistIds: Set<ComicBookCreatorId> = emptySet(),
    val storyArcIds: Set<StoryArcId> = emptySet(),
    val containerIds: Set<ContainerId> = emptySet()
) {

    val isEmpty: Boolean
        get() = text.isBlank() && seriesIds.isEmpty() && publisherIds.isEmpty() &&
                writerIds.isEmpty() && artistIds.isEmpty() && storyArcIds.isEmpty() &&
                containerIds.isEmpty()

    fun matches(comicBookCollectionEntry: ComicBookCollectionEntry): Boolean {
        if (containerIds.isNotEmpty() && comicBookCollectionEntry.containerId !in containerIds) return false

        val comicBook = comicBookCollectionEntry.comicBook
            ?: return if (containerIds.isNotEmpty()) {
                // Entry already passed the container check above (containerId is in containerIds).
                // Show pending/local entries in the viewed container even before metadata resolves.
                true
            } else {
                isEmpty || (text.isNotBlank() && comicBookCollectionEntry.scannedBarcode.contains(text.trim()))
            }

        if (seriesIds.isNotEmpty() && comicBook.series.id !in seriesIds) return false
        if (publisherIds.isNotEmpty() && comicBook.publisher.id !in publisherIds) return false
        if (writerIds.isNotEmpty() && comicBook.writers.none { it.id in writerIds }) return false
        if (artistIds.isNotEmpty() && comicBook.artists.none { it.id in artistIds }) return false
        if (storyArcIds.isNotEmpty() && comicBook.storyArcs.none { it.id in storyArcIds }) return false

        val needle = text.trim().lowercase()
        if (needle.isEmpty()) return true
        return sequenceOf(comicBook.displayTitle, comicBook.title.orEmpty(), comicBook.series.name)
            .plus(comicBook.credits.map { it.comicBookCreator.name })
            .plus(comicBook.storyArcs.map { it.name })
            .any { it.lowercase().contains(needle) }
    }
}
