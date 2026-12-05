package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.dtos.ComicBookDto
import com.guturner.longbox.contract.collecting.dtos.ReleasesResponse
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.crediting.dtos.ComicBookCreatorDto
import com.guturner.longbox.contract.crediting.mappers.ComicBookCreatorMapper
import com.guturner.longbox.contract.sorting.dtos.StoryArcDto
import com.guturner.longbox.contract.sorting.mappers.StoryArcMapper
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.domain.collecting.entities.CalendarDate
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.repositories.ComicBookCatalogRepository
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.map
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.domain.sorting.entities.StoryArc
import io.ktor.client.request.parameter
import io.ktor.http.takeFrom

/** Catalog reads with an offline fallback to the on-device comic book collection cache. */
class LongboxApiComicBookCatalogRepository(
    private val apiClient: LongboxApiClient,
    private val offlineFirstComicBookCollectionRepository: OfflineFirstComicBookCollectionRepository,
) : ComicBookCatalogRepository {

    override suspend fun findComicBookById(id: ComicBookId): Result<ComicBook> =
        when (val remote = apiClient.get<ComicBookDto> { url.takeFrom("$API_V1/comics/${id.value}") }) {
            is Result.Success -> Result.Success(ComicBookMapper.asComicBook(remote.value))

            is Result.Failure ->
                offlineFirstComicBookCollectionRepository.cachedComicDto(id.value)
                    ?.let { Result.Success(ComicBookMapper.asComicBook(it)) }
                    ?: remote
        }

    override suspend fun findComicBookCreatorById(id: ComicBookCreatorId): Result<ComicBookCreator> =
        when (val remote = apiClient.get<ComicBookCreatorDto> { url.takeFrom("$API_V1/creators/${id.value}") }) {
            is Result.Success -> {
                offlineFirstComicBookCollectionRepository.rememberCreator(remote.value) // so the blurb is there next time you're roaming
                Result.Success(ComicBookCreatorMapper.asComicBookCreator(remote.value))
            }

            is Result.Failure ->
                offlineFirstComicBookCollectionRepository.cachedCreator(id.value)
                    ?.let { Result.Success(ComicBookCreatorMapper.asComicBookCreator(it)) }
                    ?: remote
        }

    override suspend fun findStoryArcById(id: StoryArcId): Result<StoryArc> =
        when (val remote = apiClient.get<StoryArcDto> { url.takeFrom("$API_V1/arcs/${id.value}") }) {
            is Result.Success -> {
                offlineFirstComicBookCollectionRepository.rememberArc(remote.value)
                Result.Success(StoryArcMapper.asStoryArc(remote.value))
            }

            is Result.Failure ->
                offlineFirstComicBookCollectionRepository.cachedStoryArc(id.value)
                    ?.let { Result.Success(StoryArcMapper.asStoryArc(it)) }
                    ?: remote
        }

    override suspend fun findComicBookReleasesInRange(from: CalendarDate, to: CalendarDate): Result<List<ComicBook>> =
        apiClient.get<ReleasesResponse> {
            url.takeFrom("$API_V1/releases")
            parameter("from", from.toString())
            parameter("to", to.toString())
        }.map { response -> response.comics.map(ComicBookMapper::asComicBook) }
}
