package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.server.common.ApiUsageRecorder
import com.guturner.longbox.server.common.EbayConfig
import com.guturner.longbox.server.common.RateLimiter
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbaySearchResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.IOException

/**
 * eBay Browse API item search, limited to the Comics & Graphic Novels category. Every request waits for
 * a slot in [limiter], which holds the app under eBay's 5,000 Browse calls a day.
 *
 * A 401 gets one fresh token and one retry; a second 401, or a 403 (a disabled or non-compliant keyset),
 * switches eBay off through [guard] rather than repeating a request eBay has refused.
 *
 * One eBay item search; [EbayBrowseClient] is the real one.
 */
interface EbaySearch {
    /** Listings for [keywords]; with [sellers], only those sellers' listings. */
    suspend fun search(
        keywords: String,
        withAspects: Boolean,
        aspectFilter: Map<String, List<String>> = emptyMap(),
        sellers: Collection<String> = emptyList(),
    ): Result<EbaySearchResponse>
}

class EbayBrowseClient(
    private val config: EbayConfig,
    private val tokens: EbayTokenProvider,
    private val limiter: RateLimiter,
    private val guard: EbayCredentialGuard,
    private val http: HttpClient = defaultHttpClient(),
    /** Told of every search, for the API Monitor (FEAT-40). */
    private val usage: ApiUsageRecorder = ApiUsageRecorder.NONE,
) : EbaySearch {
    private val log = LoggerFactory.getLogger(EbayBrowseClient::class.java)

    /**
     * Listings matching [keywords]. With [withAspects], the answer also says which values each item specific
     * (such as Grade) takes across the matches. [aspectFilter] narrows to listings with those values.
     */
    override suspend fun search(
        keywords: String,
        withAspects: Boolean,
        aspectFilter: Map<String, List<String>>,
        sellers: Collection<String>,
    ): Result<EbaySearchResponse> {
        guard.reason?.let { return Result.Failure(EbayErrors.credentialsRejected()) }
        val url = URLBuilder(config.browseUrl + "item_summary/search").apply {
            // No keywords searches the whole Comics category, e.g. to see whether a seller lists any comics.
            if (keywords.isNotBlank()) parameters.append("q", keywords)
            parameters.append("category_ids", COMICS_CATEGORY_ID)
            parameters.append("limit", PAGE_SIZE.toString())
            if (withAspects) parameters.append("fieldgroups", "MATCHING_ITEMS,ASPECT_REFINEMENTS")
            if (aspectFilter.isNotEmpty()) parameters.append("aspect_filter", aspectFilterValue(aspectFilter))
            if (sellers.isNotEmpty()) parameters.append("filter", sellersFilterValue(sellers))
        }.build()

        var retriedWithFreshToken = false
        while (true) {
            val token = when (val minted = tokens.token()) {
                is Result.Failure -> return minted
                is Result.Success -> minted.value
            }
            if (!limiter.acquire()) {
                usage.record(IntegrationId.EBAY, RESOURCE, ApiRequestOutcome.HELD_BACK)
                return Result.Failure(EbayErrors.dailyLimitReached())
            }
            val response: HttpResponse = try {
                http.get(url) {
                    bearerAuth(token)
                    header(MARKETPLACE_HEADER, config.marketplaceId)
                    header(HttpHeaders.Accept, "application/json")
                }
            } catch (e: IOException) {
                log.warn("eBay search failed: {}", e.javaClass.simpleName)
                usage.record(IntegrationId.EBAY, RESOURCE, ApiRequestOutcome.FAILED)
                return Result.Failure(EbayErrors.unreachable())
            }
            val outcome = when {
                response.status.value in 200..299 -> ApiRequestOutcome.SUCCEEDED
                response.status == HttpStatusCode.TooManyRequests -> ApiRequestOutcome.RATE_LIMITED
                else -> ApiRequestOutcome.FAILED
            }
            usage.record(IntegrationId.EBAY, RESOURCE, outcome)

            when {
                response.status.value in 200..299 -> return Result.Success(response.body())

                response.status == HttpStatusCode.Unauthorized && !retriedWithFreshToken -> {
                    tokens.invalidate()
                    retriedWithFreshToken = true
                }

                response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden -> {
                    guard.reject("Browse API said HTTP ${response.status.value}")
                    return Result.Failure(EbayErrors.credentialsRejected())
                }

                response.status == HttpStatusCode.TooManyRequests -> {
                    val retryAfter = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull() ?: SECONDS_PER_HOUR
                    limiter.backOff(retryAfter)
                    return Result.Failure(EbayErrors.rateLimited(retryAfter))
                }

                else -> {
                    log.warn("eBay search returned HTTP {}", response.status.value)
                    return Result.Failure(EbayErrors.unreachable())
                }
            }
        }
    }

    companion object {
        /** eBay's "Comics & Graphic Novels" category. */
        const val COMICS_CATEGORY_ID = "259104"

        /** How the API Monitor names Browse searches; eBay counts them all against one daily limit. */
        const val RESOURCE = "browse"
        private const val PAGE_SIZE = 100
        private const val MARKETPLACE_HEADER = "X-EBAY-C-MARKETPLACE-ID"
        private const val SECONDS_PER_HOUR = 3_600L

        /** "sellers:{mycomicshop|tfaw}", eBay's filter for listings from only these sellers. */
        fun sellersFilterValue(sellers: Collection<String>): String = "sellers:{${sellers.joinToString("|")}}"

        fun aspectFilterValue(aspects: Map<String, List<String>>): String =
            (listOf("categoryId:$COMICS_CATEGORY_ID") + aspects.map { (name, values) -> "$name:{${values.joinToString("|")}}" })
                .joinToString(",")

        internal val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        fun defaultHttpClient() = HttpClient(OkHttp) {
            expectSuccess = false
            engine {
                // No silent connection retries: every request eBay sees is one we chose to send.
                config { retryOnConnectionFailure(false) }
            }
            install(ContentNegotiation) { json(json) }
            install(HttpTimeout) {
                requestTimeoutMillis = 15_000
                connectTimeoutMillis = 10_000
            }
        }
    }
}
