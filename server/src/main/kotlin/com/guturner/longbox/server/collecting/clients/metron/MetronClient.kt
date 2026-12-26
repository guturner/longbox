package com.guturner.longbox.server.collecting.clients.metron

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronArc
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronCreator
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronGeneric
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssue
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssueListItem
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronPage
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronSeriesListItem
import com.guturner.longbox.server.common.ApiUsageRecorder
import com.guturner.longbox.server.common.CredentialGuard
import com.guturner.longbox.server.common.MetronConfig
import com.guturner.longbox.server.common.ProviderUsageReporter
import com.guturner.longbox.server.common.RateLimiter
import com.guturner.longbox.server.common.ReportedUsage
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.basicAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.IOException

/**
 * Thin, rate-limited client for https://metron.cloud/api/.
 *  - Credentials go in the Authorization header (HTTP Basic), never in URLs.
 *  - Once Metron rejects them, the [guard] stops every further request until the server restarts. Repeating a
 *    request with bad credentials is how this server's IP was nearly blocklisted.
 *  - Pagination links are only followed if they stay on https://metron.cloud (OWASP API10:2023,
 *    unsafe consumption of APIs).
 *  - Every request is counted for the API Monitor through [usage], and Metron's own count of its burst and sustained
 *    limits, from its rate limit headers, is what [reported] gives it (FEAT-40).
 */
class MetronClient(
    private val config: MetronConfig,
    private val limiter: RateLimiter,
    private val http: HttpClient = defaultHttpClient(),
    private val usage: ApiUsageRecorder = ApiUsageRecorder.NONE,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val guard: CredentialGuard = CredentialGuard("Metron"),
    /** Metron's API root. Only tests change it, to a stand-in on this machine; pages are never followed off it. */
    private val baseUrl: String = BASE,
) : ProviderUsageReporter {
    private val base = Url(baseUrl)

    private val log = LoggerFactory.getLogger(MetronClient::class.java)

    /** What Metron's headers last said of each window, by its length in seconds. */
    @Volatile
    private var latest: Map<Long, ReportedUsage> = emptyMap()

    override suspend fun reported(): List<ReportedUsage> = latest.values.toList()

    suspend fun issuesByUpc(code: String): Result<List<MetronIssueListItem>> = getList("issue/", mapOf("upc" to code), maxPages = 1)

    suspend fun issue(id: Long): Result<MetronIssue?> = getOne("issue/$id/")

    suspend fun creator(id: Long): Result<MetronCreator?> = getOne("creator/$id/")

    suspend fun arc(id: Long): Result<MetronArc?> = getOne("arc/$id/")

    suspend fun releases(
        from: String,
        to: String,
        publisherName: String,
    ): Result<List<MetronIssueListItem>> = getList(
        "issue/",
        mapOf(
            "store_date_range_after" to from,
            "store_date_range_before" to to,
            "publisher_name" to publisherName,
        ),
        maxPages = 5,
    )

    /** The issues of series [seriesId] numbered [number], matched ignoring case: usually one (FIX-93). */
    suspend fun issuesInSeries(
        seriesId: Long,
        number: String,
    ): Result<List<MetronIssueListItem>> = getList("issue/", mapOf("series_id" to seriesId.toString(), "number" to number), maxPages = 1)

    /** Publishers whose name contains [name]; the first page is plenty for a type-ahead. */
    suspend fun publishers(name: String): Result<List<MetronGeneric>> = getList("publisher/", mapOf("name" to name), maxPages = 1)

    /** Story arcs and events whose name contains [name]; the first page is plenty for a type-ahead (FEAT-33). */
    suspend fun arcs(name: String): Result<List<MetronGeneric>> = getList("arc/", mapOf("name" to name), maxPages = 1)

    /** Series whose name contains [name], optionally limited to one publisher. A blank [name] isn't sent. */
    suspend fun series(
        name: String,
        publisherId: Long? = null,
    ): Result<List<MetronSeriesListItem>> = getList(
        "series/",
        buildMap {
            if (name.isNotBlank()) put("name", name)
            if (publisherId != null) put("publisher_id", publisherId.toString())
        },
        maxPages = 1,
    )

    private suspend inline fun <reified T> getOne(path: String): Result<T?> = when (val response = send(Url(baseUrl + path))) {
        is Result.Failure -> response

        is Result.Success -> when (response.value.status) {
            HttpStatusCode.NotFound -> Result.Success(null)
            else -> Result.Success(response.value.body<T>())
        }
    }

    private suspend inline fun <reified T> getList(
        path: String,
        params: Map<String, String>,
        maxPages: Int,
    ): Result<List<T>> {
        var url: Url? = URLBuilder(baseUrl + path).apply {
            params.forEach { (k, v) -> parameters.append(k, v) }
        }.build()
        val results = mutableListOf<T>()
        var pages = 0
        while (url != null && pages < maxPages) {
            val response = send(url)
            if (response is Result.Failure) return response
            val page = (response as Result.Success).value.body<MetronPage<T>>()
            results += page.results
            url = page.next?.let(::Url)?.takeIf { it.host == base.host && it.port == base.port && it.protocol == base.protocol }
            pages++
        }
        return Result.Success(results)
    }

    private suspend fun send(url: Url): Result<HttpResponse> {
        guard.reason?.let { return Result.Failure(ApplicationError.Unauthorized) }
        val resource = resourceOf(url)
        if (!limiter.acquire()) {
            usage.record(IntegrationId.METRON, resource, ApiRequestOutcome.HELD_BACK)
            return Result.Failure(ApplicationError.RateLimited(retryAfterSeconds = SECONDS_PER_HOUR))
        }
        val response = try {
            http.get(url) {
                basicAuth(config.username, config.password)
                header(HttpHeaders.UserAgent, config.userAgent)
                header(HttpHeaders.Accept, "application/json")
            }
        } catch (e: IOException) {
            log.warn("Metron request failed: {}", e.javaClass.simpleName)
            usage.record(IntegrationId.METRON, resource, ApiRequestOutcome.FAILED)
            return Result.Failure(ApplicationError.Offline)
        }

        // Respect the server's remaining budget even on success, so we don't burn through a window and then get a
        // 429. Metron sends a set of headers for each window (burst and sustained); the resets are epoch seconds.
        val windows = readWindows(response)
        if (windows.isNotEmpty()) latest = latest + windows.associateBy { it.windowSeconds }
        val spent = windows.filter { it.remaining <= 0 && it.resetsAtEpochMillis != null } +
            legacyWindow(response).filter { it.remaining <= 0 && it.resetsAtEpochMillis != null }
        spent.mapNotNull { it.resetsAtEpochMillis }.maxOrNull()?.let { resetsAt ->
            limiter.backOff(((resetsAt - nowMillis()) / 1_000).coerceAtLeast(1L))
        }

        val outcome = when {
            response.status == HttpStatusCode.TooManyRequests -> ApiRequestOutcome.RATE_LIMITED
            response.status.value in 200..299 || response.status == HttpStatusCode.NotFound -> ApiRequestOutcome.SUCCEEDED
            else -> ApiRequestOutcome.FAILED
        }
        usage.record(IntegrationId.METRON, resource, outcome)

        return when {
            response.status == HttpStatusCode.TooManyRequests -> {
                val retryAfter = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull() ?: 60
                limiter.backOff(retryAfter)
                Result.Failure(ApplicationError.RateLimited(retryAfter))
            }

            response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden -> {
                guard.reject("HTTP ${response.status.value}")
                Result.Failure(ApplicationError.Unauthorized)
            }

            response.status.value in 200..299 || response.status == HttpStatusCode.NotFound ->
                Result.Success(response)

            else -> Result.Failure(ApplicationError.Unexpected("Metron HTTP ${response.status.value}"))
        }
    }

    /** Metron's `X-RateLimit-Burst-*` and `X-RateLimit-Sustained-*` headers, for each window it sent all three of. */
    private fun readWindows(response: HttpResponse): List<ReportedUsage> = WINDOW_HEADERS.mapNotNull { (name, seconds) ->
        val limit = response.headers["X-RateLimit-$name-Limit"]?.toIntOrNull() ?: return@mapNotNull null
        val remaining = response.headers["X-RateLimit-$name-Remaining"]?.toIntOrNull() ?: return@mapNotNull null
        val reset = response.headers["X-RateLimit-$name-Reset"]?.toLongOrNull()
        ReportedUsage(seconds, limit, remaining, reset?.times(1_000))
    }

    /** The single `X-RateLimit-Remaining`/`-Reset` pair older Metron versions sent; only used to back off. */
    private fun legacyWindow(response: HttpResponse): List<ReportedUsage> {
        val remaining = response.headers["X-RateLimit-Remaining"]?.toIntOrNull() ?: return emptyList()
        val reset = response.headers["X-RateLimit-Reset"]?.toLongOrNull() ?: return emptyList()
        return listOf(ReportedUsage(0, 0, remaining, reset * 1_000))
    }

    companion object {
        private const val METRON_HOST = "metron.cloud"
        private const val BASE = "https://$METRON_HOST/api/"
        private const val SECONDS_PER_HOUR = 3_600L

        /** Metron's two windows, by the name in their headers (metron-project.github.io/blog/api-best-practices). */
        private val WINDOW_HEADERS = listOf("Burst" to 60L, "Sustained" to 86_400L)

        /** "issue" for https://metron.cloud/api/issue/1/: what the API Monitor charts requests by. */
        internal fun resourceOf(url: Url): String = url.encodedPath.removePrefix("/api/").substringBefore('/').ifEmpty { "api" }

        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        fun defaultHttpClient() = HttpClient(OkHttp) {
            expectSuccess = false
            engine {
                // OkHttp silently retries failed connections by default; disable so timeouts
                // and connection errors surface immediately rather than doubling requests.
                config { retryOnConnectionFailure(false) }
            }
            install(ContentNegotiation) { json(json) }
            install(HttpTimeout) {
                requestTimeoutMillis = 20_000
                connectTimeoutMillis = 10_000
            }
        }
    }
}
