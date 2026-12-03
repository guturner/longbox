package com.guturner.longbox.data

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.scanning.entities.ComicBookIssueNumber

object Fixtures {
    fun makeDcComicBook(): ComicBook {
        val dc = ComicBookPublisher(PublisherId(2), "DC Comics")
        val series = ComicBookSeries(ComicBookSeriesId(99), "Superman", "Superman", 1, 2024)
        return makeComicBook(dc, series)
    }

    fun makeBatmanComicBook(): ComicBook {
        val dc = ComicBookPublisher(PublisherId(2), "DC Comics")
        val batman = ComicBookSeries(ComicBookSeriesId(10), "Batman", "Batman", 3, 2016)
        return makeComicBook(dc, batman)
    }

    private fun makeComicBook(publisher: ComicBookPublisher, series: ComicBookSeries): ComicBook {
        return ComicBook(
            id = ComicBookId(1),
            publisher = publisher,
            series = series,
            issueNumber = ComicBookIssueNumber("1"),
            title = null, coverDate = null, storeDate = null, summary = null,
            coverA = ComicBookCover("Cover A", null, null),
            variantCovers = emptyList(), credits = emptyList(), storyArcs = emptyList(), upc = null,
        )
    }
}
