package com.guturner.longbox.data.tagging.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.tagging.dtos.AttachUserStoryArcRequest
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcDto
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcListResponse
import com.guturner.longbox.contract.tagging.dtos.UserStoryArcSortDto
import com.guturner.longbox.contract.tagging.mappers.UserStoryArcMapper
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import io.ktor.client.call.body
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The account's arcs list (FEAT-33). The last copy fetched is kept on the device, so the list and
 * its badges show away from home; changes need the server, like moving comics between containers.
 * The order the user chose for the list (FIX-98) is kept with it.
 */
class OfflineFirstUserStoryArcRepository(
    private val apiClient: LongboxApiClient,
    private val store: KeyValueStore,
    scope: CoroutineScope,
) : UserStoryArcRepository {

    private val json = apiClient.json
    private val cache = MutableStateFlow(UserStoryArcListResponse(emptyList()))
    private val cacheMutex = Mutex()

    private val loaded = scope.launch {
        store.read(LocalStoreKeys.STORY_ARCS)
            ?.let { runCatching { json.decodeFromString(UserStoryArcListResponse.serializer(), it) }.getOrNull() }
            ?.let { cache.value = it }
    }

    override fun observeArcs(): Flow<List<UserStoryArc>> = cache.map {
        it.arcs
    }.distinctUntilChanged().map { arcs -> arcs.map(UserStoryArcMapper::asUserStoryArc) }

    override fun observeSort(): Flow<UserStoryArcSort> = cache.map { asSort(it.sort) }.distinctUntilChanged()

    override suspend fun saveSort(sort: UserStoryArcSort): Result<Unit> {
        val before = cacheMutex.withLock {
            loaded.join()
            cache.value.sort
        }
        val chosen = UserStoryArcMapper.asUserStoryArcSortDto(sort)
        // Shows straight away; the list is the same on every device once the server has it.
        updateSort { chosen }
        val result = apiClient.send {
            method = HttpMethod.Put
            url.takeFrom("$API_V1/story-arcs/sort")
            contentType(ContentType.Application.Json)
            setBody(chosen)
        }
        if (result is Result.Failure) {
            // Put back, unless something else changed it in the meantime.
            updateSort { current -> if (current == chosen) before else current }
            return result
        }
        return Result.Success(Unit)
    }

    override suspend fun refreshArcs(): Result<Unit> {
        loaded.join()
        return when (val result = apiClient.get<UserStoryArcListResponse> { url.takeFrom("$API_V1/story-arcs") }) {
            is Result.Success -> {
                val sort = result.value.sort
                update { result.value.arcs }
                // A server older than FIX-98 sends no order; keep the one the device has.
                if (sort != null) updateSort { sort }
                Result.Success(Unit)
            }

            is Result.Failure -> result
        }
    }

    override suspend fun createArc(draft: UserStoryArcDraft): Result<UserStoryArc> = save(HttpMethod.Post, "$API_V1/story-arcs", draft)

    override suspend fun updateArc(
        id: UserStoryArcId,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc> = save(HttpMethod.Put, "$API_V1/story-arcs/${id.value}", draft)

    override suspend fun deleteArc(id: UserStoryArcId): Result<Unit> {
        val result = apiClient.send {
            method = HttpMethod.Delete
            url.takeFrom("$API_V1/story-arcs/${id.value}")
        }
        // Already gone (deleted on another device) counts as done.
        if (result is Result.Failure && result.error != ApplicationError.NotFound) return result
        update { arcs -> arcs.filterNot { it.id == id.value } }
        return Result.Success(Unit)
    }

    override suspend fun attachArc(
        id: UserStoryArcId,
        entryIds: List<ComicBookCollectionEntryId>,
    ): Result<Unit> = done(
        apiClient.send {
            method = HttpMethod.Post
            url.takeFrom("$API_V1/story-arcs/${id.value}/entries")
            contentType(ContentType.Application.Json)
            setBody(AttachUserStoryArcRequest(entryIds.map { it.value }))
        },
    )

    override suspend fun detachArc(
        id: UserStoryArcId,
        entryId: ComicBookCollectionEntryId,
    ): Result<Unit> = done(
        apiClient.send {
            method = HttpMethod.Delete
            url.takeFrom("$API_V1/story-arcs/${id.value}/entries/${entryId.value}")
        },
    )

    private suspend fun save(
        method: HttpMethod,
        path: String,
        draft: UserStoryArcDraft,
    ): Result<UserStoryArc> {
        val result = apiClient.send {
            this.method = method
            url.takeFrom(path)
            contentType(ContentType.Application.Json)
            setBody(UserStoryArcMapper.asSaveUserStoryArcRequest(draft))
        }
        return when (result) {
            is Result.Success -> {
                val dto = runCatching { result.value.body<UserStoryArcDto>() }.getOrNull()
                    ?: return Result.Failure(ApplicationError.Unexpected("Unexpected server response"))
                update { arcs -> arcs.filterNot { it.id == dto.id } + dto }
                Result.Success(UserStoryArcMapper.asUserStoryArc(dto))
            }

            is Result.Failure -> result
        }
    }

    private fun done(result: Result<*>): Result<Unit> = when (result) {
        is Result.Success -> Result.Success(Unit)
        is Result.Failure -> result
    }

    /** Changes the list, by name as the server sorts it, and keeps it on the device. */
    private suspend fun update(change: (List<UserStoryArcDto>) -> List<UserStoryArcDto>) =
        keep { it.copy(arcs = change(it.arcs).sortedBy { arc -> arc.name.lowercase() }) }

    /** Changes the order the list shows in, and keeps it on the device. */
    private suspend fun updateSort(change: (UserStoryArcSortDto?) -> UserStoryArcSortDto?) = keep { it.copy(sort = change(it.sort)) }

    private suspend fun keep(change: (UserStoryArcListResponse) -> UserStoryArcListResponse) = cacheMutex.withLock {
        loaded.join()
        val changed = change(cache.value)
        store.write(LocalStoreKeys.STORY_ARCS, json.encodeToString(UserStoryArcListResponse.serializer(), changed))
        cache.value = changed
    }

    /** One a newer app version saved, which this one can't show, shows as the default. */
    private fun asSort(dto: UserStoryArcSortDto?): UserStoryArcSort = dto?.let(UserStoryArcMapper::asUserStoryArcSort) ?: UserStoryArcSort.DEFAULT
}
