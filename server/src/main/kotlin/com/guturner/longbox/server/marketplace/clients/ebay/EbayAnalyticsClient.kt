package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.server.common.EbayConfig
import com.guturner.longbox.server.common.ProviderUsageReporter
import com.guturner.longbox.server.common.ReportedUsage
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayRateLimitsResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.serialization.ContentConvertException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * eBay's own count of the Browse API's call limits (FEAT-40), from the Developer Analytics API's `getRateLimits`, for the
 * API Monitor. It takes the same application token as Browse searches. Its answer is kept for [cacheMillis], so opening
 * the monitor again doesn't ask again, and it's never asked while [guard] has switched eBay off. If eBay refuses this
 * call (a keyset without access to it), it isn't asked again until restart, and the monitor counts Browse calls itself.
 */
class EbayAnalyticsClient(
    private val config: EbayConfig,
    private val tokens: EbayTokenProvider,
    private val guard: EbayCredentialGuard,
    private val http: HttpClient,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val cacheMillis: Long = CACHE_MILLIS,
) : ProviderUsageReporter {
    private val log = LoggerFactory.getLogger(EbayAnalyticsClient::class.java)
    private val lock = Mutex()
    private var cached: List<ReportedUsage> = emptyList()
    private var cachedAt: Long? = null

    @Volatile
    private var refused = false

    override suspend fun reported(): List<ReportedUsage> = lock.withLock {
        if (guard.reason != null || refused) return emptyList()
        val at = cachedAt
        if (at != null && nowMillis() - at < cacheMillis) return cached
        // Whatever happens, wait out the cache before asking again, so a failing call isn't repeated per page view.
        cachedAt = nowMillis()
        cached = fetch()
        cached
    }

    private suspend fun fetch(): List<ReportedUsage> {
        val token = when (val minted = tokens.token()) {
            is Result.Failure -> return emptyList()
            is Result.Success -> minted.value
        }
        val url = URLBuilder(config.analyticsUrl + "rate_limit/").apply {
            parameters.append("api_context", "buy")
            parameters.append("api_name", "browse")
        }.build()
        val response = try {
            http.get(url) {
                bearerAuth(token)
                header(HttpHeaders.Accept, "application/json")
            }
        } catch (e: IOException) {
            log.warn("eBay usage request failed: {}", e.javaClass.simpleName)
            return emptyList()
        }
        return when {
            response.status == HttpStatusCode.OK -> try {
                usageOf(response.body<EbayRateLimitsResponse>())
            } catch (e: ContentConvertException) {
                log.warn("eBay sent a usage answer Longbox can't read")
                emptyList()
            }

            // Not a bad key (Browse would have said): this keyset may not use the Analytics API. Don't ask again.
            response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden -> {
                log.warn("eBay refused the usage request (HTTP {}); estimating eBay usage from Longbox's own counts", response.status.value)
                refused = true
                emptyList()
            }

            // 204 when eBay has nothing to say yet; anything else is passing trouble.
            else -> emptyList()
        }
    }

    companion object {
        private const val CACHE_MILLIS = 5 * 60_000L

        /** The Browse API's rates, one per time window. */
        internal fun usageOf(response: EbayRateLimitsResponse): List<ReportedUsage> = response.rateLimits
            .filter { it.apiName.equals("browse", ignoreCase = true) || it.apiName == null }
            .flatMap { it.resources }
            .filter { it.name.contains("browse", ignoreCase = true) }
            .flatMap { it.rates }
            .mapNotNull { rate ->
                val window = rate.timeWindow ?: return@mapNotNull null
                val limit = rate.limit ?: return@mapNotNull null
                val remaining = rate.remaining ?: rate.count?.let { limit - it } ?: return@mapNotNull null
                val reset = rate.reset?.let { text ->
                    try {
                        Instant.parse(text).toEpochMilli()
                    } catch (e: DateTimeParseException) {
                        null
                    }
                }
                ReportedUsage(window, limit.toInt(), remaining.toInt(), reset)
            }
            .distinctBy { it.windowSeconds }
    }
}
