package com.guturner.longbox.data.marketplace.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.marketplace.dtos.PreferredSellersDto
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.map
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import io.ktor.client.call.body
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException

/** Preferred sellers through the Longbox server, which keeps them in Postgres (FEAT-42). Editing needs a connection. */
class LongboxApiPreferredSellerRepository(private val apiClient: LongboxApiClient) : PreferredSellerRepository {

    override suspend fun preferredSellers(): Result<List<String>> = apiClient.get<PreferredSellersDto> { url.takeFrom(PATH) }.map { it.sellers }

    override suspend fun save(sellers: List<String>): Result<List<String>> {
        val response = apiClient.send {
            method = HttpMethod.Put
            url.takeFrom(PATH)
            contentType(ContentType.Application.Json)
            setBody(PreferredSellersDto(sellers))
        }
        return when (response) {
            is Result.Failure -> response

            is Result.Success -> try {
                Result.Success(response.value.body<PreferredSellersDto>().sellers)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Result.Failure(ApplicationError.Unexpected("Unexpected response format from server"))
            }
        }
    }

    private companion object {
        const val PATH = "$API_V1/marketplace/preferred-sellers"
    }
}
