package com.guturner.longbox.presentation.monitoring

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.domain.monitoring.entities.ApiUsageCount
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport
import com.guturner.longbox.domain.monitoring.entities.ApiWindowSeries
import com.guturner.longbox.domain.monitoring.repositories.ApiUsageRepository
import kotlinx.coroutines.CompletableDeferred

/** A small report: Metron with two limits over three bars, ComicVine with a per-resource one (FEAT-40). */
object MonitoringFixtures {
    val burst = ApiLimit("burst", 20, 60, warnAt = 16, blockAt = 18)
    val sustained = ApiLimit("sustained", 5_000, 86_400, warnAt = 3_750, blockAt = 4_500)
    val hourly = ApiLimit("hourly", 200, 3_600, warnAt = 150, blockAt = 180, perResource = true)

    val metron = ApiProviderUsage(
        provider = IntegrationId.METRON,
        resources = listOf("issue", "series"),
        limits = listOf(burst, sustained),
        statuses = listOf(
            ApiLimitStatus("burst", null, used = 17, remaining = 3, resetsAtEpochMillis = 200_000, source = ApiUsageSource.REPORTED),
            ApiLimitStatus("sustained", null, used = 40, remaining = 4_960, resetsAtEpochMillis = null, source = ApiUsageSource.REPORTED),
        ),
        requests = listOf(
            ApiUsageCount(0, "issue", ApiRequestOutcome.SUCCEEDED, 4),
            ApiUsageCount(0, "series", ApiRequestOutcome.SUCCEEDED, 1),
            ApiUsageCount(2, "issue", ApiRequestOutcome.SUCCEEDED, 17),
            ApiUsageCount(2, "issue", ApiRequestOutcome.HELD_BACK, 3),
        ),
        windows = listOf(ApiWindowSeries("burst", null, listOf(5, 0, 17)), ApiWindowSeries("sustained", null, listOf(25, 25, 45))),
    )

    val comicVine = ApiProviderUsage(
        provider = IntegrationId.COMICVINE,
        resources = listOf("issue", "story_arc"),
        limits = listOf(hourly),
        statuses = listOf(
            ApiLimitStatus("hourly", "issue", used = 185, remaining = 15, resetsAtEpochMillis = null, source = ApiUsageSource.ESTIMATED),
            ApiLimitStatus("hourly", "story_arc", used = 2, remaining = 198, resetsAtEpochMillis = null, source = ApiUsageSource.ESTIMATED),
        ),
        requests = listOf(ApiUsageCount(1, "story_arc", ApiRequestOutcome.SUCCEEDED, 2)),
        windows = listOf(ApiWindowSeries("hourly", "issue", listOf(100, 150, 185)), ApiWindowSeries("hourly", "story_arc", listOf(0, 2, 2))),
    )

    fun report(range: ApiUsageRange = ApiUsageRange.DAY) = ApiUsageReport(
        range = range,
        bucketStarts = listOf(0L, 900_000L, 1_800_000L),
        providers = listOf(metron, comicVine),
        generatedAtEpochMillis = 2_000_000,
    )
}

/** Answers with [answer] for each range asked; [gate] holds the answer back. */
class MockApiUsageRepository : ApiUsageRepository {
    val asked = mutableListOf<ApiUsageRange>()
    var answer: (ApiUsageRange) -> Result<ApiUsageReport> = { Result.Success(MonitoringFixtures.report(it)) }
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun findUsage(range: ApiUsageRange): Result<ApiUsageReport> {
        asked += range
        gate?.await()
        return answer(range)
    }

    fun failWith(error: ApplicationError) {
        answer = { Result.Failure(error) }
    }
}
