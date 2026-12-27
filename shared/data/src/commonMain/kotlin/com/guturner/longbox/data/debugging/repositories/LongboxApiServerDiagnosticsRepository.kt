package com.guturner.longbox.data.debugging.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.debugging.dtos.ServerDiagnosticsResponse
import com.guturner.longbox.contract.debugging.mappers.ServerDiagnosticsMapper
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics
import com.guturner.longbox.domain.debugging.repositories.ServerDiagnosticsRepository
import io.ktor.http.takeFrom

/** How the server says it's doing, for a debug dump (#155). */
class LongboxApiServerDiagnosticsRepository(private val apiClient: LongboxApiClient) : ServerDiagnosticsRepository {
    override val serverUrl: String get() = apiClient.baseUrl

    override suspend fun findDiagnostics(): Result<ServerDiagnostics> =
        when (val response = apiClient.get<ServerDiagnosticsResponse> { url.takeFrom("$API_V1/diagnostics") }) {
            is Result.Failure -> response
            is Result.Success -> Result.Success(ServerDiagnosticsMapper.asServerDiagnostics(response.value))
        }
}
