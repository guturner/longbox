package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.dtos.AddComicBookRequest
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionAddRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Comics added from the catalog without a barcode, through the Longbox server (FEAT-55). Adding one needs a connection,
 * as finding it in the catalog does. The collection is fetched again afterwards, so the comic shows at once.
 */
@OptIn(ExperimentalUuidApi::class)
class LongboxApiComicBookCollectionAddRepository(
    private val apiClient: LongboxApiClient,
    private val collection: ComicBookCollectionRepository,
) : ComicBookCollectionAddRepository {

    /**
     * The id of each add that failed, by comic. The server may have made the change all the same, its answer lost on the
     * way, so trying again sends the same id and can't add a second copy.
     */
    private val failedIds = mutableMapOf<ComicBookId, String>()

    override suspend fun addComicBook(
        comicBookId: ComicBookId,
        targetContainerId: ContainerId?,
    ): Result<Unit> {
        val mutationId = failedIds[comicBookId] ?: Uuid.random().toString()
        val sent = apiClient.send {
            method = HttpMethod.Post
            url.takeFrom("$API_V1/collection/comics")
            contentType(ContentType.Application.Json)
            setBody(AddComicBookRequest(comicBookId.value, mutationId, targetContainerId?.value))
        }
        return when (sent) {
            is Result.Failure -> sent.also { failedIds[comicBookId] = mutationId }

            // Added once the server took it; a refresh that fails only means the list catches up later.
            is Result.Success -> {
                failedIds -= comicBookId
                collection.refreshComicBookCollection()
                Result.Success(Unit)
            }
        }
    }
}
