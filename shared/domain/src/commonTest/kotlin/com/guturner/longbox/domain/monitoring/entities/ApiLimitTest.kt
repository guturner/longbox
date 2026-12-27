package com.guturner.longbox.domain.monitoring.entities

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiUsageLevel
import com.guturner.longbox.domain.monitoring.constants.ApiUsageSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ApiLimitTest {

    private val burst = ApiLimit("burst", requests = 20, windowSeconds = 60, warnAt = 16, blockAt = 18)

    @Test
    fun testTheLevelFollowsTheThresholds() {
        // Then
        assertEquals(ApiUsageLevel.OK, burst.levelOf(15))
        assertEquals(ApiUsageLevel.WARN, burst.levelOf(16))
        assertEquals(ApiUsageLevel.BLOCK, burst.levelOf(18))
        assertEquals(ApiUsageLevel.BLOCK, burst.levelOf(25))
    }

    @Test
    fun testItsDescribedAsTheProviderPublishesIt() {
        // Then
        assertEquals("20 per minute", burst.description)
        assertEquals("200 per hour per resource", ApiLimit("hourly", 200, 3_600, 150, 180, perResource = true).description)
        assertEquals("10 per 90 seconds", ApiLimit("odd", 10, 90, 5, 9).description)
    }

    @Test
    fun testWindowsAreCountedInWholeMinutes() {
        // Then: a part minute rounds up, and a window under a minute is one
        assertEquals(1, burst.windowMinutes)
        assertEquals(2, ApiLimit("odd", 10, 90, 5, 9).windowMinutes)
        assertEquals(1, ApiLimit("pace", 1, 1, 1, 1).windowMinutes)
        assertEquals(1_440, ApiLimit("day", 5_000, 86_400, 3_750, 4_500).windowMinutes)
    }

    @Test
    fun testThresholdsMustFitTheLimit() {
        // Then
        assertFailsWith<IllegalArgumentException> { ApiLimit("x", 0, 60, 1, 1) }
        assertFailsWith<IllegalArgumentException> { ApiLimit("x", 20, 0, 1, 1) }
        assertFailsWith<IllegalArgumentException> { ApiLimit("x", 20, 60, 1, 21) }
        assertFailsWith<IllegalArgumentException> { ApiLimit("x", 20, 60, 19, 18) }
        assertFailsWith<IllegalArgumentException> { ApiLimit("x", 20, 60, 0, 18) }
    }

    @Test
    fun testAWindowWithoutANameIsGivenInSeconds() {
        // Then
        assertEquals("20 per 90 seconds", burst.copy(windowSeconds = 90).description)
    }

    @Test
    fun testAProviderIsAsBusyAsItsWorstLimitAndCalmWithNone() {
        // Given
        fun provider(vararg used: Pair<String, Int>) = ApiProviderUsage(
            IntegrationId.METRON,
            resources = listOf("issue"),
            limits = listOf(burst),
            statuses = used.map { (key, count) ->
                ApiLimitStatus(key, resource = null, used = count, remaining = null, resetsAtEpochMillis = null, source = ApiUsageSource.entries.first())
            },
            requests = emptyList(),
            windows = emptyList(),
        )

        // Then: a status for a limit this app doesn't know counts for nothing
        assertEquals(ApiUsageLevel.WARN, provider("burst" to 3, "burst" to 17).level)
        assertEquals(ApiUsageLevel.OK, provider("mystery" to 5_000).level)
        assertEquals(ApiUsageLevel.OK, provider().level)
    }
}
