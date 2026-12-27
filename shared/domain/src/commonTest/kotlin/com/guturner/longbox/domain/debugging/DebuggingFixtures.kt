package com.guturner.longbox.domain.debugging

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.constants.IntegrationStatus
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.domain.debugging.entities.DatabaseDiagnostics
import com.guturner.longbox.domain.debugging.entities.DebugDump
import com.guturner.longbox.domain.debugging.entities.IntegrationDiagnostics
import com.guturner.longbox.domain.debugging.entities.ServerDiagnostics
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport

/** A dump of an app and server with nothing wrong (#155). */
object DebuggingFixtures {
    const val NOW = 1_800_000_000_000L

    val healthyServer = ServerDiagnostics(
        generatedAtEpochMillis = NOW,
        startedAtEpochMillis = NOW - 86_400_000,
        memoryUsedMegabytes = 120,
        memoryMaxMegabytes = 512,
        database = DatabaseDiagnostics(true, 2, "9", activeConnections = 1, idleConnections = 4, waitingRequests = 0, maxConnections = 5),
        integrations = listOf(
            IntegrationDiagnostics(IntegrationId.METRON, IntegrationStatus.READY, null, listOf("catalog")),
            IntegrationDiagnostics(IntegrationId.EBAY, IntegrationStatus.OFF, null, emptyList()),
        ),
    )

    val quietHour = ApiUsageReport(ApiUsageRange.HOUR, bucketStarts = listOf(NOW - 60_000), providers = emptyList(), generatedAtEpochMillis = NOW)

    val healthy = DebugDump(
        createdAtEpochMillis = NOW,
        environment = ClientEnvironment("Desktop", "1.2.3", "Windows 11"),
        serverUrl = "https://longbox.test",
        entries = emptyList(),
        startsLate = false,
        usage = Result.Success(quietHour),
        server = Result.Success(healthyServer),
    )
}
