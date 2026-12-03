package com.guturner.longbox.domain

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.scanning.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.sorting.entities.StoryArcRef

object Fixtures {
    val dcComicBookPublisher = ComicBookPublisher(PublisherId(2), "DC Comics")
    val marvelComicBookPublisher = ComicBookPublisher(PublisherId(1), "Marvel")

    val batmanComicBookSeries = ComicBookSeries(ComicBookSeriesId(10), "Batman", "Batman", 3, 2016)
    val absoluteBatmanComicBookSeries = ComicBookSeries(ComicBookSeriesId(11), "Absolute Batman", "Absolute Batman", 1, 2024)
    val xMenComicBookSeries = ComicBookSeries(ComicBookSeriesId(20), "X-Men", "X-Men", 7, 2024)

    val kingComicBookCreator = ComicBookCreatorRef(ComicBookCreatorId(100), "Tom King")
    val snyderComicBookCreator = ComicBookCreatorRef(ComicBookCreatorId(101), "Scott Snyder")
    val dragottaComicBookCreator = ComicBookCreatorRef(ComicBookCreatorId(102), "Nick Dragotta")
    val janinComicBookCreator = ComicBookCreatorRef(ComicBookCreatorId(103), "Mikel Janín")

    val absolutePowerStoryArc = StoryArcRef(StoryArcId(500), "Absolute Power")

    fun comicBook(
        id: Long,
        series: ComicBookSeries,
        number: String,
        publisher: ComicBookPublisher = dcComicBookPublisher,
        storeDate: CalendarDate? = null,
        credits: List<ComicBookCreatorCredit> = emptyList(),
        arcs: List<StoryArcRef> = emptyList(),
        variants: List<ComicBookCover> = emptyList(),
    ) = ComicBook(
        id = ComicBookId(id),
        publisher = publisher,
        series = series,
        issueNumber = ComicBookIssueNumber(number),
        title = null,
        coverDate = null,
        storeDate = storeDate,
        summary = null,
        coverA = ComicBookCover("Cover A", "https://example.test/$id.jpg", null),
        variantCovers = variants,
        credits = credits,
        storyArcs = arcs,
        upc = null,
    )

    fun writer(c: ComicBookCreatorRef) = ComicBookCreatorCredit(c, setOf(ComicBookCreatorRole.WRITER))
    fun penciller(c: ComicBookCreatorRef) = ComicBookCreatorCredit(c, setOf(ComicBookCreatorRole.PENCILLER))

    fun comicBookCollectionEntry(
        comicBook: ComicBook?,
        addedAtMillis: Long,
        state: ComicBookCollectionEntryLifecycleState = ComicBookCollectionEntryLifecycleState.IN_STACK
    ) = ComicBookCollectionEntry(
            ComicBookCollectionEntryId("e$addedAtMillis"),
            "000000000000",
            state,
            comicBook,
            null,
            addedAtMillis
        )
}
