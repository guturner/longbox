package com.guturner.longbox.domain.collecting.entities

import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.sorting.entities.StoryArcRef
import com.guturner.longbox.domain.scanning.entities.ComicBookIssueNumber

data class ComicBook(
    val id: ComicBookId,
    val publisher: ComicBookPublisher,
    val series: ComicBookSeries,
    val issueNumber: ComicBookIssueNumber,
    val title: String?,
    val coverDate: CalendarDate?,
    /** In-store (release) date, which usually differs from the cover date. */
    val storeDate: CalendarDate?,
    val summary: String?,
    /** Main cover (Cover A); used as the library thumbnail. */
    val coverA: ComicBookCover,
    val variantCovers: List<ComicBookCover>,
    val credits: List<ComicBookCreatorCredit>,
    /** Story arcs, which is where crossover events such as "Absolute Power" live. */
    val storyArcs: List<StoryArcRef>,
    val upc: String?,
) {
    val displayTitle: String get() = "${series.name} #${issueNumber.raw}"

    val writers: List<ComicBookCreatorRef>
        get() = credits.filter { ComicBookCreatorRole.WRITER in it.roles }.map { it.comicBookCreator }

    val artists: List<ComicBookCreatorRef>
        get() = credits.filter { credit -> credit.roles.any { it.isInteriorArt } }.map { it.comicBookCreator }

    val coverArtists: List<ComicBookCreatorRef>
        get() = credits.filter { ComicBookCreatorRole.COVER_ARTIST in it.roles }.map { it.comicBookCreator }

    /** Cover A plus every variant, in catalog order. */
    val allCovers: List<ComicBookCover> get() = listOf(coverA) + variantCovers
}
