package com.guturner.longbox.presentation

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.scanning.entities.ComicBookIssueNumber

object Fixtures {
    val dcComicBookPublisher = ComicBookPublisher(PublisherId(1), "DC Comics")
    val imageComicsComicBookPublisher = ComicBookPublisher(PublisherId(2), "Image Comics")
    val dynamiteEntertainmentComicBookPublisher = ComicBookPublisher(PublisherId(3), "Dynamite Entertainment")

    fun comicBook(id: Long, publisher: ComicBookPublisher) = ComicBook(
        id = ComicBookId(id),
        publisher = publisher,
        series = ComicBookSeries(ComicBookSeriesId(id), "Series $id", "Series $id", 1, 2024),
        issueNumber = ComicBookIssueNumber("1"),
        title = null, coverDate = null, storeDate = null, summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = emptyList(), credits = emptyList(), storyArcs = emptyList(), upc = null,
    )

    /** An entry is resolved (IN_STACK) when it has a [comicBook], and a failed lookup when it doesn't. */
    fun comicBookCollectionEntry(
        id: ComicBookCollectionEntryId,
        comicBook: ComicBook? = null,
        state: ComicBookCollectionEntryLifecycleState =
            if (comicBook == null) ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED
            else ComicBookCollectionEntryLifecycleState.IN_STACK,
        scannedBarcode: String = "75960609558200111",
        ownedCoverName: String? = null,
        addedAtEpochMillis: Long = 0,
        containerId: ContainerId? = null,
        isQueuedOnDevice: Boolean = false,
    ) = ComicBookCollectionEntry(
        id = id,
        scannedBarcode = scannedBarcode,
        state = state,
        comicBook = comicBook,
        ownedCoverName = ownedCoverName,
        addedAtEpochMillis = addedAtEpochMillis,
        isQueuedOnDevice = isQueuedOnDevice,
        containerId = containerId,
    )
}
