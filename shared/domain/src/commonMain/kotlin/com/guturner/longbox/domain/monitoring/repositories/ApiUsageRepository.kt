package com.guturner.longbox.domain.monitoring.repositories

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.entities.ApiUsageReport

/**
 * The server's outside API usage (FEAT-40): Metron, ComicVine and eBay, against the limits in its `integrations.yml`.
 * The server's own, shared by everyone on it; read-only, and only from the server.
 */
interface ApiUsageRepository {
    suspend fun findUsage(range: ApiUsageRange): Result<ApiUsageReport>
}
