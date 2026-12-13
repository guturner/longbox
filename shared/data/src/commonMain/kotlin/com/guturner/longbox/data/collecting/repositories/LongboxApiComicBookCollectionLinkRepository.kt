package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.dtos.LinkEntryRequest
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.takeFrom

/**
 * Scans linked to their comic by hand, through the Longbox server, which keeps the links for the account (FIX-93).
 * Linking needs a connection, as finding the comic in the catalog does. After a change the collection is fetched
 * again, since every copy with the barcode may have moved.
 */
class LongboxApiComicBookCollectionLinkRepository(
    private val apiClient: LongboxApiClient,
    private val collection: ComicBookCollectionRepository,
) : ComicBookCollectionLinkRepository {

    override suspend fun linkComicBookCollectionEntry(
        entryId: ComicBookCollectionEntryId,
        comicBookId: ComicBookId,
    ): Result<Unit> = afterRefresh(
        apiClient.send {
            method = HttpMethod.Put
            url.takeFrom(linkPath(entryId))
            contentType(ContentType.Application.Json)
            setBody(LinkEntryRequest(comicBookId.value))
        },
    )

    override suspend fun unlinkComicBookCollectionEntry(entryId: ComicBookCollectionEntryId): Result<Unit> = afterRefresh(
        apiClient.send {
            method = HttpMethod.Delete
            url.takeFrom(linkPath(entryId))
        },
    )

    /** The change is made once the server took it; a refresh that fails only means the list catches up later. */
    private suspend fun afterRefresh(sent: Result<*>): Result<Unit> = when (sent) {
        is Result.Failure -> sent

        is Result.Success -> {
            collection.refreshComicBookCollection()
            Result.Success(Unit)
        }
    }

    private fun linkPath(entryId: ComicBookCollectionEntryId) = "$API_V1/collection/${entryId.value}/link"
}
