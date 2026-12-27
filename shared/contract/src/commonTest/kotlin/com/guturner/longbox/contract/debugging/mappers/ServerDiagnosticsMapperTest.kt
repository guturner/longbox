package com.guturner.longbox.contract.debugging.mappers

import com.guturner.longbox.contract.debugging.dtos.DatabaseDiagnosticsDto
import com.guturner.longbox.contract.debugging.dtos.IntegrationDiagnosticsDto
import com.guturner.longbox.contract.debugging.dtos.ServerDiagnosticsResponse
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus
import com.guturner.longbox.domain.debugging.entities.DatabaseDiagnostics
import com.guturner.longbox.domain.debugging.entities.IntegrationDiagnostics
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals

class ServerDiagnosticsMapperTest {
    @Test
    fun testDiagnosticsSurviveTheWire() {
        // Given
        val diagnostics = ServerDiagnostics(
            generatedAtEpochMillis = 2,
            startedAtEpochMillis = 1,
            memoryUsedMegabytes = 3,
            memoryMaxMegabytes = 4,
            database = DatabaseDiagnostics(true, 5, "9", 6, 7, 8, 9),
            integrations = listOf(IntegrationDiagnostics(IntegrationId.METRON, IntegrationStatus.REJECTED, "HTTP 401", listOf("catalog"))),
        )

        // Then
        assertEquals(diagnostics, ServerDiagnosticsMapper.asServerDiagnostics(ServerDiagnosticsMapper.asServerDiagnosticsResponse(diagnostics)))
    }

    @Test
    fun testWhatANewerServerAddsIsLeftOut() {
        // Given
        val dto = ServerDiagnosticsResponse(
            generatedAt = 2,
            startedAt = 1,
            database = DatabaseDiagnosticsDto(reachable = false),
            integrations = listOf(
                IntegrationDiagnosticsDto("metron", "HALF_READY"),
                IntegrationDiagnosticsDto("not a name!", "READY"),
                IntegrationDiagnosticsDto("gcd", "READY"),
            ),
        )

        // Then
        assertEquals(listOf(IntegrationId("gcd")), ServerDiagnosticsMapper.asServerDiagnostics(dto).integrations.map { it.id })
    }
}
