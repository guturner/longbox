package com.guturner.longbox.server

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import java.time.Instant
import java.util.UUID

object Fixtures {
    val dcComicBookPublisher = ComicBookPublisher(PublisherId(1), "DC Comics")

    fun comicBook(
        id: Long,
        variantCovers: List<ComicBookCover> = emptyList(),
    ) = ComicBook(
        id = ComicBookId(id),
        publisher = dcComicBookPublisher,
        series = ComicBookSeries(ComicBookSeriesId(1), "Batman", "Batman", 1, 2024),
        issueNumber = ComicBookIssueNumber("1"),
        title = null,
        coverDate = null,
        storeDate = null,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = variantCovers,
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )

    /** A freshly scanned entry: pending, not yet looked up or sorted. */
    fun comicBookCollectionEntry(
        id: UUID,
        scannedBarcode: String? = "75960609558200111",
        state: ComicBookCollectionEntryLifecycleState = ComicBookCollectionEntryLifecycleState.PENDING,
        addedAt: Instant = Instant.EPOCH,
    ) = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId(id.toString()),
        scannedBarcode = scannedBarcode,
        state = state,
        comicBook = null,
        ownedCoverName = null,
        addedAtEpochMillis = addedAt.toEpochMilli(),
    )
}
