package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.PublisherId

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
    /** Metron's arcs and the user's own (FEAT-33): a comic matches if it's in any of them. */
    val storyArcs: Set<StoryArcKey> = emptySet(),
    val containerIds: Set<ContainerId> = emptySet(),
    /** Who appears in the comic (FEAT-49): a comic matches if any of them do. */
    val characters: Set<CharacterId> = emptySet(),
) {

    val isEmpty: Boolean
        get() = text.isBlank() && seriesIds.isEmpty() && publisherIds.isEmpty() &&
            writerIds.isEmpty() && artistIds.isEmpty() && storyArcs.isEmpty() &&
            containerIds.isEmpty() && characters.isEmpty()

    fun matches(comicBookCollectionEntry: ComicBookCollectionEntry): Boolean {
        if (containerIds.isNotEmpty() && comicBookCollectionEntry.containerId !in containerIds) return false

        val comicBook = comicBookCollectionEntry.comicBook
            ?: return if (containerIds.isNotEmpty()) {
                // Entry already passed the container check above (containerId is in containerIds).
                // Show pending/local entries in the viewed container even before metadata resolves.
                true
            } else {
                isEmpty || (text.isNotBlank() && comicBookCollectionEntry.scannedBarcode.orEmpty().contains(text.trim()))
            }

        if (seriesIds.isNotEmpty() && comicBook.series.id !in seriesIds) return false
        if (publisherIds.isNotEmpty() && comicBook.publisher.id !in publisherIds) return false
        if (writerIds.isNotEmpty() && comicBook.writers.none { it.id in writerIds }) return false
        if (artistIds.isNotEmpty() && comicBook.artists.none { it.id in artistIds }) return false
        if (storyArcs.isNotEmpty() && comicBookCollectionEntry.storyArcKeys().none { it in storyArcs }) return false
        if (characters.isNotEmpty() && comicBook.characters.orEmpty().none { it.id in characters }) return false

        val needle = text.trim().lowercase()
        if (needle.isEmpty()) return true
        return sequenceOf(comicBook.displayTitle, comicBook.title.orEmpty(), comicBook.series.name)
            .plus(comicBook.credits.map { it.comicBookCreator.name })
            .plus(comicBook.storyArcs.map { it.name })
            .plus(comicBookCollectionEntry.userStoryArcs.map { it.name })
            .plus(comicBook.characters.orEmpty().map { it.name })
            .any { it.lowercase().contains(needle) }
    }
}

/** Every arc the comic is in: Metron's, and the ones the user attached by hand (FEAT-33). */
fun ComicBookCollectionEntry.storyArcKeys(): Set<StoryArcKey> =
    comicBook?.storyArcs.orEmpty().map { StoryArcKey.Catalog(it.id) }.toSet() + userStoryArcs.map { StoryArcKey.of(it) }
