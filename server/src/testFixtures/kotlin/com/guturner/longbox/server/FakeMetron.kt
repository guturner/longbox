package com.guturner.longbox.server

import com.guturner.longbox.server.collecting.clients.metron.MetronClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CompletableDeferred
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A stand-in for metron.cloud, for tests that run the whole server. It knows the issues in [issues], by id, by barcode,
 * by series and by release week; answers searches for their series, publishers and arcs; and keeps every request it
 * was sent. Anything else is an empty page, or a 404 for a single thing.
 *
 * It's written by hand from Metron's published serializers, so nothing here notices Metron changing;
 * `scripts/metron-drift.py` compares its answers with the real thing's.
 */
class FakeMetron {
    /** An issue Metron knows, in Metron's own JSON. */
    data class Issue(
        val id: Long,
        val upc: String,
        val series: String,
        val number: String,
        val storeDate: String = "2026-12-16",
        val seriesId: Long = 9000,
        val publisher: String = "DC Comics",
        val summary: String = "",
        val arcs: List<Arc> = emptyList(),
        val characters: List<String> = emptyList(),
        /** Its ComicVine id, when Metron knows one. */
        val cvId: Long? = null,
    )

    data class Arc(
        val id: Long,
        val name: String,
        val description: String = "",
        /** Its ComicVine id, when Metron knows one. */
        val cvId: Long? = null,
    )

    val issues = CopyOnWriteArrayList<Issue>()
    val requests = CopyOnWriteArrayList<HttpRequestData>()

    /** Set to answer every request with this status instead, as when Metron refuses our credentials. */
    @Volatile
    var failWith: HttpStatusCode? = null

    /** Sent as Retry-After along with [failWith], as with a 429. */
    @Volatile
    var retryAfterSeconds: Long? = null

    /** Unreachable: requests are sent, and get no answer. */
    @Volatile
    var isOffline = false

    /** Slow to answer: requests arrive and wait until this completes, so a scan stays pending meanwhile. */
    @Volatile
    var hold: CompletableDeferred<Unit>? = null

    fun httpClient(): HttpClient = HttpClient(
        MockEngine { request ->
            requests += request
            hold?.await()
            if (isOffline) throw IOException("No route to host")
            answer(request)
        },
    ) {
        expectSuccess = false
        install(ContentNegotiation) { json(MetronClient.json) }
    }

    private fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        failWith?.let { status ->
            return respond("", status, retryAfterSeconds?.let { headersOf(HttpHeaders.RetryAfter, it.toString()) } ?: headersOf())
        }
        val path = request.url.encodedPath.removePrefix("/api/")
        val query = request.url.parameters
        fun id(prefix: String) = path.removePrefix(prefix).trimEnd('/').toLongOrNull()
        return when {
            path == "issue/" -> page(
                issues.filter { issue ->
                    query["upc"]?.let { it == issue.upc } ?: true &&
                        query["series_id"]?.let { it.toLongOrNull() == issue.seriesId } ?: true &&
                        query["number"]?.let { it.equals(issue.number, ignoreCase = true) } ?: true &&
                        query["publisher_name"]?.let { it == issue.publisher } ?: true &&
                        query["store_date_range_after"]?.let { issue.storeDate >= it } ?: true &&
                        query["store_date_range_before"]?.let { issue.storeDate <= it } ?: true
                },
                ::listItem,
            )

            path.startsWith("issue/") -> issues.firstOrNull { it.id == id("issue/") }?.let { json(detail(it)) } ?: notFound()

            path == "creator/$WRITER_ID/" -> json(
                """{"id":$WRITER_ID,"name":"Scott Snyder","desc":"Writer of Batman and Absolute Batman.","birth":"1976-01-01"}""",
            )

            path == "arc/" -> page(arcs().filter { it.name.contains(query["name"].orEmpty(), ignoreCase = true) }) { """{"id":${it.id},"name":"${it.name}"}""" }

            path.startsWith("arc/") -> arcs().firstOrNull { it.id == id("arc/") }
                ?.let { json("""{"id":${it.id},"name":"${it.name}","desc":"${it.description}","cv_id":${it.cvId}}""") } ?: notFound()

            path == "series/" -> page(
                issues.distinctBy { it.seriesId }.filter { issue ->
                    issue.series.contains(query["name"].orEmpty(), ignoreCase = true) &&
                        query["publisher_id"]?.let { it.toLong() == publisherId(issue.publisher) } ?: true
                },
            ) { issue ->
                """
                {"id":${issue.seriesId},"series":"${issue.series} (2024)","year_began":2024,"issue_count":${issues.count { it.seriesId == issue.seriesId }},
                 "publisher":{"id":${publisherId(issue.publisher)},"name":"${issue.publisher}"}}
                """.trimIndent()
            }

            path == "publisher/" -> page(
                issues.map { it.publisher }.distinct().filter { it.contains(query["name"].orEmpty(), ignoreCase = true) },
            ) { """{"id":${publisherId(it)},"name":"$it"}""" }

            else -> page(emptyList<Issue>(), ::listItem)
        }
    }

    private fun arcs() = issues.flatMap { it.arcs }.distinctBy { it.id }

    private fun <T> MockRequestHandleScope.page(
        found: List<T>,
        item: (T) -> String,
    ) = json("""{"count":${found.size},"next":null,"results":[${found.joinToString(",", transform = item)}]}""")

    private fun MockRequestHandleScope.json(body: String) = respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun MockRequestHandleScope.notFound() = respond("", HttpStatusCode.NotFound)

    private fun listItem(issue: Issue) =
        """{"id":${issue.id},"number":"${issue.number}","series":{"id":${issue.seriesId},"name":"${issue.series}"},"store_date":"${issue.storeDate}"}"""

    private fun detail(issue: Issue) =
        """
        {"id":${issue.id},"cv_id":${issue.cvId},"publisher":{"id":${publisherId(issue.publisher)},"name":"${issue.publisher}"},
         "series":{"id":${issue.seriesId},"name":"${issue.series}","sort_name":"${issue.series}","volume":1,"year_began":2024},
         "number":"${issue.number}","name":["The Zoo, Part One"],"store_date":"${issue.storeDate}","upc":"${issue.upc}",
         "desc":"${issue.summary}",
         "credits":[{"id":$WRITER_ID,"creator":"Scott Snyder","role":[{"id":1,"name":"Writer"}]}],
         "characters":[${issue.characters.mapIndexed { i, name -> """{"id":${issue.id * 10 + i},"name":"$name"}""" }.joinToString(",")}],
         "arcs":[${issue.arcs.joinToString(",") { """{"id":${it.id},"name":"${it.name}"}""" }}]}
        """.trimIndent()

    companion object {
        /** Scott Snyder, who wrote every issue here. */
        const val WRITER_ID = 10L

        /** The id Metron gives the publisher called [name]. */
        fun publisherId(name: String): Long = name.hashCode().toLong() and 0xFFFF
    }
}
