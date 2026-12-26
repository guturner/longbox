package com.guturner.longbox.server.collecting.clients.comicvine

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineIssue
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineRef
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineResponse
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineStatus
import com.guturner.longbox.server.collecting.clients.comicvine.dtos.ComicVineStoryArc
import com.guturner.longbox.server.common.ApiUsageRecorder
import com.guturner.longbox.server.common.ComicVineConfig
import com.guturner.longbox.server.common.CredentialGuard
import com.guturner.longbox.server.common.RateLimiter
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.slf4j.LoggerFactory
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Rate-limited client for https://comicvine.gamespot.com/api/ (FEAT-45). ComicVine is free for non-commercial
 * use at 200 requests per resource per hour, and blocks clients that send bursts, so:
 *  - Each resource (issue, story_arc, story_arcs) has its own hourly budget, [ComicVineLimits.requestsPerHour]. When
 *    it's spent, or ComicVine says to slow down, requests to it fail at once with RateLimited instead of waiting,
 *    and Longbox falls back to Metron.
 *  - All requests share one pace of one every 1.5 seconds.
 *  - Once ComicVine rejects the key, or answers with a page that isn't JSON (its firewall's block page), the
 *    [guard] stops every further request until the server restarts. Retrying is how IPs get banned.
 *  - The key goes in the query string, as ComicVine requires, so URLs are never logged.
 *  - ComicVine doesn't say how much of its budget is spent, so every request is counted through [usage] and the API
 *    Monitor estimates it from those counts (FEAT-40).
 */
class ComicVineClient(
    private val config: ComicVineConfig,
    limits: ComicVineLimits,
    private val guard: CredentialGuard = CredentialGuard("ComicVine"),
    private val http: HttpClient = defaultHttpClient(),
    private val pace: RateLimiter = RateLimiter(listOf(RateLimiter.Window(PACE_MILLIS, 1, waits = true))),
    budget: () -> RateLimiter = { RateLimiter(listOf(RateLimiter.Window(RateLimiter.HOUR, limits.requestsPerHour, waits = false))) },
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val usage: ApiUsageRecorder = ApiUsageRecorder.NONE,
    /** ComicVine's API root. Only tests change it, to a stand-in on this machine. */
    private val baseUrl: String = BASE,
) {
    private val log = LoggerFactory.getLogger(ComicVineClient::class.java)
    private val budgets = RESOURCES.associateWith { budget() }

    /** When ComicVine said to slow down, its resource rests until this time, in epoch millis. */
    private val pausedUntil = ConcurrentHashMap<String, Long>()

    suspend fun issue(id: Long): Result<ComicVineIssue?> = get(ISSUE, "issue/4000-$id/", ISSUE_FIELDS, emptyMap(), ComicVineIssue.serializer())

    suspend fun storyArc(id: Long): Result<ComicVineStoryArc?> =
        get(STORY_ARC, "story_arc/4045-$id/", STORY_ARC_FIELDS, emptyMap(), ComicVineStoryArc.serializer())

    /**
     * Story arcs whose name contains [query], from the story arc list. (ComicVine's `search` endpoint returns no
     * results at all when asked for only some fields.) Only plain characters are sent, so a search never trips the
     * firewall, and never the commas or colons that separate the list's filters.
     */
    suspend fun searchStoryArcs(query: String): Result<List<ComicVineRef>> {
        val cleaned = cleanQuery(query).replace(FILTER_SEPARATORS, " ").replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return Result.Success(emptyList())
        val params = mapOf("filter" to "name:$cleaned", "limit" to SEARCH_LIMIT.toString())
        return when (val found = get(STORY_ARCS, "story_arcs/", "id,name", params, ListSerializer(ComicVineRef.serializer()))) {
            is Result.Failure -> found
            is Result.Success -> Result.Success(found.value.orEmpty())
        }
    }

    private suspend fun <T> get(
        resource: String,
        path: String,
        fields: String,
        params: Map<String, String>,
        serializer: KSerializer<T>,
    ): Result<T?> {
        guard.reason?.let { return Result.Failure(ApplicationError.Unauthorized) }
        if (nowMillis() < (pausedUntil[resource] ?: 0L) || !budgets.getValue(resource).acquire()) {
            usage.record(IntegrationId.COMICVINE, resource, ApiRequestOutcome.HELD_BACK)
            return Result.Failure(ApplicationError.RateLimited(SECONDS_PER_HOUR))
        }
        pace.acquire()

        val url = URLBuilder(baseUrl + path).apply {
            parameters.append("api_key", config.apiKey)
            parameters.append("format", "json")
            parameters.append("field_list", fields)
            params.forEach { (name, value) -> parameters.append(name, value) }
        }.build()
        val (status, body) = try {
            val response = http.get(url) {
                header(HttpHeaders.UserAgent, config.userAgent)
                header(HttpHeaders.Accept, "application/json")
            }
            response.status.value to response.bodyAsText()
        } catch (e: IOException) {
            log.warn("ComicVine {} request failed: {}", resource, e.javaClass.simpleName)
            usage.record(IntegrationId.COMICVINE, resource, ApiRequestOutcome.FAILED)
            return Result.Failure(ApplicationError.Offline)
        }
        return read(resource, status, body, serializer).also { result ->
            val outcome = when {
                result is Result.Success -> ApiRequestOutcome.SUCCEEDED
                (result as Result.Failure).error is ApplicationError.RateLimited -> ApiRequestOutcome.RATE_LIMITED
                else -> ApiRequestOutcome.FAILED
            }
            usage.record(IntegrationId.COMICVINE, resource, outcome)
        }
    }

    private fun <T> read(
        resource: String,
        status: Int,
        body: String,
        serializer: KSerializer<T>,
    ): Result<T?> {
        val envelope = try {
            json.decodeFromString(ComicVineResponse.serializer(JsonElement.serializer()), body)
        } catch (e: SerializationException) {
            // A server error page is passing trouble; any other page that isn't JSON is ComicVine blocking us.
            if (status >= 500) return Result.Failure(ApplicationError.Unexpected("ComicVine HTTP $status"))
            guard.reject("HTTP $status with a page that isn't JSON, likely its firewall blocking this IP")
            return Result.Failure(ApplicationError.Unauthorized)
        }
        return when {
            envelope.statusCode == ComicVineStatus.INVALID_API_KEY || status == HTTP_UNAUTHORIZED || status == HTTP_FORBIDDEN -> {
                guard.reject("the API key was refused (HTTP $status, status ${envelope.statusCode})")
                Result.Failure(ApplicationError.Unauthorized)
            }

            envelope.statusCode == ComicVineStatus.RATE_LIMITED || status == HTTP_TOO_MANY || status == HTTP_ENHANCE_YOUR_CALM -> {
                log.warn("ComicVine rate-limited {} requests; pausing them for an hour", resource)
                pausedUntil[resource] = nowMillis() + RateLimiter.HOUR
                Result.Failure(ApplicationError.RateLimited(SECONDS_PER_HOUR))
            }

            envelope.statusCode == ComicVineStatus.OBJECT_NOT_FOUND || status == HTTP_NOT_FOUND -> Result.Success(null)

            envelope.statusCode == ComicVineStatus.OK -> try {
                Result.Success(envelope.results?.let { json.decodeFromJsonElement(serializer, it) })
            } catch (e: SerializationException) {
                Result.Failure(ApplicationError.Unexpected("ComicVine sent an answer Longbox can't read ($resource)"))
            }

            else -> Result.Failure(ApplicationError.Unexpected("ComicVine status ${envelope.statusCode}: ${envelope.error.take(MAX_ERROR_LENGTH)}"))
        }
    }

    companion object {
        private const val HOST = "comicvine.gamespot.com"
        private const val BASE = "https://$HOST/api/"
        private const val ISSUE = "issue"
        private const val STORY_ARC = "story_arc"
        private const val STORY_ARCS = "story_arcs"

        /** The resources ComicVine counts separately, each with its own hourly budget. */
        val RESOURCES = listOf(ISSUE, STORY_ARC, STORY_ARCS)
        private val FILTER_SEPARATORS = Regex("[,:]")
        private const val ISSUE_FIELDS = "id,name,issue_number,deck,description,story_arc_credits,character_credits,site_detail_url"
        private const val STORY_ARC_FIELDS = "id,name,deck,description,image,site_detail_url"
        private const val SEARCH_LIMIT = 20
        private const val PACE_MILLIS = 1_500L
        private const val SECONDS_PER_HOUR = 3_600L
        private const val MAX_ERROR_LENGTH = 100
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_TOO_MANY = 429

        /** ComicVine's own "slow down" status. */
        private const val HTTP_ENHANCE_YOUR_CALM = 420

        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        /** Letters, digits, spaces and everyday punctuation only, at most 100 characters. */
        fun cleanQuery(query: String): String = query.replace(UNSAFE_QUERY, " ").replace(Regex("\\s+"), " ").trim().take(MAX_QUERY_LENGTH)

        private val UNSAFE_QUERY = Regex("[^\\p{L}\\p{N} '.,:!?&-]")
        private const val MAX_QUERY_LENGTH = 100

        fun defaultHttpClient() = HttpClient(OkHttp) {
            expectSuccess = false
            followRedirects = false // a redirect would resend the key somewhere else
            engine { config { retryOnConnectionFailure(false) } }
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000
                connectTimeoutMillis = 10_000
            }
        }
    }
}

/** How much of ComicVine's 200 requests per resource per hour Longbox spends, from `integrations.yml`. */
data class ComicVineLimits(
    /** For each of issue, story arc and story arc search lookups. */
    val requestsPerHour: Int = 180,
    /** The share of the issue budget the background refresh may use, leaving the rest for pages being viewed. */
    val backgroundRequestsPerHour: Int = 120,
) {
    init {
        require(requestsPerHour in 1..MAX_PER_HOUR) { "comicvine.requestsPerHour must be 1 to $MAX_PER_HOUR (ComicVine allows 200)" }
        require(backgroundRequestsPerHour in 0..requestsPerHour) { "comicvine.backgroundRequestsPerHour must be 0 to requestsPerHour" }
    }

    companion object {
        const val MAX_PER_HOUR = 195
    }
}
