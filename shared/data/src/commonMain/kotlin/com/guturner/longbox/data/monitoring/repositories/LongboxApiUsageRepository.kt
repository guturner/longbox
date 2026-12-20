package com.guturner.longbox.data.monitoring.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.monitoring.dtos.ApiUsageResponse
import com.guturner.longbox.contract.monitoring.mappers.ApiUsageMapper
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
import com.guturner.longbox.domain.monitoring.repositories.ApiUsageRepository
import io.ktor.http.takeFrom

/** The server's outside API usage, for the API Monitor (FEAT-40). Live only: there's nothing to show offline. */
class LongboxApiUsageRepository(private val apiClient: LongboxApiClient) : ApiUsageRepository {
    override suspend fun findUsage(range: ApiUsageRange): Result<ApiUsageReport> {
        val response = apiClient.get<ApiUsageResponse> {
            url.takeFrom("$API_V1/api-usage")
            url.parameters.append("range", range.key)
        }
        return when (response) {
            is Result.Failure -> response

            is Result.Success -> ApiUsageMapper.asApiUsageReport(response.value)?.let { Result.Success(it) }
                ?: Result.Failure(ApplicationError.Unexpected("The server answered for a range this app doesn't know"))
        }
    }
}
