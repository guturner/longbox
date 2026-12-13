package com.guturner.longbox.server.collecting.clients.metron

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronArc
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronCreator
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronGeneric
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssue
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronIssueListItem
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronPage
import com.guturner.longbox.server.collecting.clients.metron.dtos.MetronSeriesListItem
import com.guturner.longbox.server.collecting.clients.metron.entities.MetronRateLimiter
import com.guturner.longbox.server.common.MetronConfig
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
 *  - Pagination links are only followed if they stay on metron.cloud (OWASP API10:2023,
 *    unsafe consumption of APIs).
 */
class MetronClient(
    private val config: MetronConfig,
    private val limiter: MetronRateLimiter,
    private val http: HttpClient = defaultHttpClient(),
) {
    private val log = LoggerFactory.getLogger(MetronClient::class.java)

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

    private suspend inline fun <reified T> getOne(path: String): Result<T?> = when (val response = send(Url(BASE + path))) {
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
        var url: Url? = URLBuilder(BASE + path).apply {
            params.forEach { (k, v) -> parameters.append(k, v) }
        }.build()
        val results = mutableListOf<T>()
        var pages = 0
        while (url != null && pages < maxPages) {
            val response = send(url)
            if (response is Result.Failure) return response
            val page = (response as Result.Success).value.body<MetronPage<T>>()
            results += page.results
            url = page.next?.let(::Url)?.takeIf { it.host == METRON_HOST && it.protocol.name == "https" }
            pages++
        }
        return Result.Success(results)
    }

    private suspend fun send(url: Url): Result<HttpResponse> {
        if (!limiter.acquire()) return Result.Failure(ApplicationError.RateLimited(retryAfterSeconds = SECONDS_PER_HOUR))
        val response = try {
            http.get(url) {
                basicAuth(config.username, config.password)
                header(HttpHeaders.UserAgent, config.userAgent)
                header(HttpHeaders.Accept, "application/json")
            }
        } catch (e: IOException) {
            log.warn("Metron request failed: {}", e.javaClass.simpleName)
            return Result.Failure(ApplicationError.Offline)
        }

        // Respect the server's remaining budget even on success, so we don't burn through the
        // window and then get a 429. X-RateLimit-Reset is epoch seconds.
        val remaining = response.headers["X-RateLimit-Remaining"]?.toLongOrNull()
        val reset = response.headers["X-RateLimit-Reset"]?.toLongOrNull()
        if (remaining != null && remaining == 0L && reset != null) {
            val retryAfterSeconds = (reset - System.currentTimeMillis() / 1_000).coerceAtLeast(1L)
            limiter.backOff(retryAfterSeconds)
        }

        return when {
            response.status == HttpStatusCode.TooManyRequests -> {
                val retryAfter = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull() ?: 60
                limiter.backOff(retryAfter)
                Result.Failure(ApplicationError.RateLimited(retryAfter))
            }

            response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden -> {
                log.error("Metron rejected our credentials (HTTP {}); stopping retries", response.status.value)
                Result.Failure(ApplicationError.Unauthorized)
            }

            response.status.value in 200..299 || response.status == HttpStatusCode.NotFound ->
                Result.Success(response)

            else -> Result.Failure(ApplicationError.Unexpected("Metron HTTP ${response.status.value}"))
        }
    }

    companion object {
        private const val METRON_HOST = "metron.cloud"
        private const val BASE = "https://$METRON_HOST/api/"
        private const val SECONDS_PER_HOUR = 3_600L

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
