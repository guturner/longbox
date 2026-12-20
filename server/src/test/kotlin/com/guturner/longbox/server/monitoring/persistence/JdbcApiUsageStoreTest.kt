package com.guturner.longbox.server.monitoring.persistence

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.monitoring.ports.ApiUsageRow
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** [JdbcApiUsageStore] against a real, migrated Postgres (FEAT-40). Skipped when Docker isn't running. */
class JdbcApiUsageStoreTest {

    private lateinit var db: Database
    private lateinit var store: JdbcApiUsageStore

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
        store = JdbcApiUsageStore(db)
    }

    private fun row(
        minute: Long,
        requests: Int,
        outcome: ApiRequestOutcome = ApiRequestOutcome.SUCCEEDED,
        resource: String = "issue",
    ) = ApiUsageRow(IntegrationId.METRON, resource, minute, outcome, requests)

    @Test
    fun testCountsForTheSameMinuteAddUp() = runTest {
        // When: two flushes in one minute
        store.add(listOf(row(100, 3), row(100, 1, ApiRequestOutcome.HELD_BACK)))
        store.add(listOf(row(100, 2)))

        // Then
        assertEquals(setOf(row(100, 5), row(100, 1, ApiRequestOutcome.HELD_BACK)), store.since(0).toSet())
    }

    @Test
    fun testSinceIsFromThatMinuteOn() = runTest {
        // Given
        store.add(listOf(row(99, 1), row(100, 1), row(101, 1, resource = "series")))

        // When / Then: oldest first
        assertEquals(listOf(row(100, 1), row(101, 1, resource = "series")), store.since(100))
    }

    @Test
    fun testPruningForgetsOlderMinutes() = runTest {
        // Given
        store.add(listOf(row(99, 1), row(100, 1)))

        // When
        store.pruneBefore(100)

        // Then
        assertEquals(listOf(row(100, 1)), store.since(0))
    }
}
