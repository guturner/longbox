package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.dtos.IssueSearchResponse
import com.guturner.longbox.contract.collecting.dtos.PublisherSearchResponse
import com.guturner.longbox.contract.collecting.dtos.SeriesSearchResponse
import com.guturner.longbox.contract.collecting.dtos.StoryArcSearchResponse
import com.guturner.longbox.contract.collecting.mappers.CatalogSearchMapper
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookSeriesSummary
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogSearchRepository
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.map
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import io.ktor.client.request.parameter
import io.ktor.http.takeFrom

/** Catalog search through the Longbox server, which caches Metron. Search needs a connection; there's no offline fallback. */
class LongboxApiComicBookCatalogSearchRepository(private val apiClient: LongboxApiClient) : ComicBookCatalogSearchRepository {
    override suspend fun searchPublishers(query: String): Result<List<ComicBookPublisher>> = apiClient.get<PublisherSearchResponse> {
        url.takeFrom("$API_V1/catalog/publishers")
        parameter("q", query)
    }.map { response -> response.publishers.map(CatalogSearchMapper::asComicBookPublisher) }

    override suspend fun searchSeries(
        query: String,
        publisherId: PublisherId?,
    ): Result<List<ComicBookSeriesSummary>> = apiClient.get<SeriesSearchResponse> {
        url.takeFrom("$API_V1/catalog/series")
        parameter("q", query)
        if (publisherId != null) parameter("publisherId", publisherId.value)
    }.map { response -> response.series.map(CatalogSearchMapper::asComicBookSeriesSummary) }

    override suspend fun searchIssues(
        seriesId: ComicBookSeriesId,
        issueNumber: String,
    ): Result<List<ComicBook>> = apiClient.get<IssueSearchResponse> {
        url.takeFrom("$API_V1/catalog/issues")
        parameter("seriesId", seriesId.value)
        parameter("number", issueNumber.trim())
    }.map { response -> response.issues.map(ComicBookMapper::asComicBook) }

    override suspend fun searchIssuesByBarcode(barcode: String): Result<List<ComicBook>> = apiClient.get<IssueSearchResponse> {
        url.takeFrom("$API_V1/catalog/issues")
        parameter("barcode", barcode)
    }.map { response -> response.issues.map(ComicBookMapper::asComicBook) }

    override suspend fun searchStoryArcs(query: String): Result<List<StoryArcRef>> = apiClient.get<StoryArcSearchResponse> {
        url.takeFrom("$API_V1/catalog/arcs")
        parameter("q", query)
    }.map { response -> response.arcs.map(CatalogSearchMapper::asStoryArcRef) }
}
