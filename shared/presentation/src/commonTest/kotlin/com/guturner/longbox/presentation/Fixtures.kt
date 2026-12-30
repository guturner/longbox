package com.guturner.longbox.presentation

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container

object Fixtures {
    val dcComicBookPublisher = ComicBookPublisher(PublisherId(1), "DC Comics")
    val imageComicsComicBookPublisher = ComicBookPublisher(PublisherId(2), "Image Comics")
    val dynamiteEntertainmentComicBookPublisher = ComicBookPublisher(PublisherId(3), "Dynamite Entertainment")

    fun comicBook(
        id: Long,
        publisher: ComicBookPublisher,
    ) = ComicBook(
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
            if (comicBook == null) {
                ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED
            } else {
                ComicBookCollectionEntryLifecycleState.IN_STACK
            },
        scannedBarcode: String? = "75960609558200111",
        ownedCoverName: String? = null,
        addedAtEpochMillis: Long = 0,
        containerId: ContainerId? = null,
        isQueuedOnDevice: Boolean = false,
        copyCount: Int = 1,
    ) = ComicBookCollectionEntry(
        id = id,
        scannedBarcode = scannedBarcode,
        state = state,
        comicBook = comicBook,
        ownedCoverName = ownedCoverName,
        addedAtEpochMillis = addedAtEpochMillis,
        isQueuedOnDevice = isQueuedOnDevice,
        copyCount = copyCount,
        containerId = containerId,
    )

    /** [count] resolved comics filed in [containerId], each with its own barcode, so a box can be filled. */
    fun entriesIn(
        containerId: ContainerId,
        count: Int,
    ) = (1..count).map { n ->
        comicBookCollectionEntry(
            ComicBookCollectionEntryId("${containerId.value}-$n"),
            state = ComicBookCollectionEntryLifecycleState.IN_BOX,
            scannedBarcode = "filler-$n",
            containerId = containerId,
        )
    }

    fun container(
        id: String,
        kind: ContainerKind = ContainerKind.STACK,
        name: String = "Container $id",
        createdAtEpochMillis: Long = 0,
        sortOrder: Int = 0,
        entryCount: Int = 0,
        countedAtEpochMillis: Long? = null,
    ) = Container(
        id = ContainerId(id),
        name = name,
        kind = kind,
        entryCount = entryCount,
        createdAtEpochMillis = createdAtEpochMillis,
        sortOrder = sortOrder,
        countedAtEpochMillis = countedAtEpochMillis,
    )
}
