package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher

/** Type-ahead lookups against the comic book catalog: pull list entries, the arcs list, and scans linked by hand. */
interface ComicBookCatalogSearchRepository {

    /** Publishers whose name contains [query]. */
    suspend fun searchPublishers(query: String): Result<List<ComicBookPublisher>>

    /**
     * Series whose name contains [query], optionally limited to one publisher. With a
     * [publisherId], a blank [query] lists that publisher's series.
     */
    suspend fun searchSeries(
        query: String,
        publisherId: PublisherId? = null,
    ): Result<List<ComicBookSeriesSummary>>

    /** Story arcs and events whose name contains [query] (FEAT-33). */
    suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>>

    /**
     * The issues of [seriesId] numbered [issueNumber], usually one: how a scan the catalog couldn't match is linked to
     * its comic by hand (FIX-93). A blank [issueNumber] finds nothing.
     */
    suspend fun searchIssues(
        seriesId: ComicBookSeriesId,
        issueNumber: String,
    ): Result<List<ComicBook>>

    /**
     * Every issue the catalog lists under [barcode], in each form it may hold it ([ComicBookBarcode.catalogForms]): for
     * a 1976-1993 newsstand code, that month's issue of each year, so the one in hand can be picked (FIX-101). Empty
     * for a code that doesn't parse.
     */
    suspend fun searchIssuesByBarcode(barcode: String): Result<List<ComicBook>>
}
