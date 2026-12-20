package com.guturner.longbox.contract.monitoring.mappers

import com.guturner.longbox.contract.monitoring.dtos.ApiLimitDto
import com.guturner.longbox.contract.monitoring.dtos.ApiLimitStatusDto
import com.guturner.longbox.contract.monitoring.dtos.ApiProviderUsageDto
import com.guturner.longbox.contract.monitoring.dtos.ApiUsageCountDto
import com.guturner.longbox.contract.monitoring.dtos.ApiUsageResponse
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.domain.monitoring.entities.ApiUsageCount
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
import com.guturner.longbox.domain.monitoring.entities.ApiWindowSeries
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ApiUsageMapperTest {

    private val report = ApiUsageReport(
        range = ApiUsageRange.HOUR,
        bucketStarts = listOf(0L, 60_000L),
        providers = listOf(
            ApiProviderUsage(
                provider = IntegrationId.METRON,
                resources = listOf("issue"),
                limits = listOf(ApiLimit("burst", 20, 60, warnAt = 16, blockAt = 18)),
                statuses = listOf(ApiLimitStatus("burst", null, used = 3, remaining = 17, resetsAtEpochMillis = 90_000, source = ApiUsageSource.REPORTED)),
                requests = listOf(ApiUsageCount(1, "issue", ApiRequestOutcome.HELD_BACK, 2)),
                windows = listOf(ApiWindowSeries("burst", null, listOf(0, 3))),
            ),
        ),
        generatedAtEpochMillis = 120_000,
    )

    @Test
    fun testAReportSurvivesTheTrip() {
        // When
        val back = ApiUsageMapper.asApiUsageReport(ApiUsageMapper.asApiUsageResponse(report))

        // Then
        assertEquals(report, back)
    }

    @Test
    fun testWhatThisAppDoesntKnowIsLeftOut() {
        // Given: a newer server's outcome, source, provider name and a limit that doesn't hold together
        val dto = ApiUsageResponse(
            range = "hour",
            providers = listOf(
                ApiProviderUsageDto(
                    provider = "metron",
                    limits = listOf(ApiLimitDto("burst", 20, 60, 16, 18), ApiLimitDto("broken", 20, 60, warnAt = 19, blockAt = 18)),
                    statuses = listOf(ApiLimitStatusDto("burst", used = 1, source = "GUESSED")),
                    requests = listOf(ApiUsageCountDto(0, "issue", "TELEPORTED", 1)),
                ),
                ApiProviderUsageDto(provider = "Not A Name!"),
            ),
        )

        // When
        val metron = ApiUsageMapper.asApiUsageReport(dto)!!.providers.single()

        // Then
        assertEquals(listOf("burst"), metron.limits.map { it.key })
        assertEquals(ApiUsageSource.ESTIMATED, metron.statuses.single().source)
        assertEquals(emptyList(), metron.requests)
    }

    @Test
    fun testAnUnknownRangeIsNoReport() {
        // Then
        assertNull(ApiUsageMapper.asApiUsageReport(ApiUsageResponse(range = "year")))
    }
}
