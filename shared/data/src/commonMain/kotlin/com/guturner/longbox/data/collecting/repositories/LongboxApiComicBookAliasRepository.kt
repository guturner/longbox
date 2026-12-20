package com.guturner.longbox.data.collecting.repositories

import com.guturner.longbox.contract.collecting.mappers.ComicBookCollectionEntryMapper
import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.repositories.ComicBookAliasRepository
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.takeFrom

/**
 * The user's own titles and issue numbers for their issues (FEAT-48), kept for the account by the Longbox server.
 * Saving one needs a connection, as changing an arc's alias does. After a change the collection is fetched again,
 * since the alias comes on each copy of the issue.
 */
class LongboxApiComicBookAliasRepository(
    private val apiClient: LongboxApiClient,
    private val collection: ComicBookCollectionRepository,
) : ComicBookAliasRepository {

    override suspend fun saveAlias(
        comicBookId: ComicBookId,
        alias: ComicBookAlias,
    ): Result<Unit> {
        val sent = apiClient.send {
            method = HttpMethod.Put
            url.takeFrom("$API_V1/collection/comics/${comicBookId.value}/alias")
            contentType(ContentType.Application.Json)
            setBody(ComicBookCollectionEntryMapper.asComicBookAliasDto(alias))
        }
        return when (sent) {
            is Result.Failure -> sent

            // Saved once the server took it; a refresh that fails only means the list catches up later.
            is Result.Success -> {
                collection.refreshComicBookCollection()
                Result.Success(Unit)
            }
        }
    }
}
