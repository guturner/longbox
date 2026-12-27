package com.guturner.longbox.data.common.clients

import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.CSRF_HEADER
import com.guturner.longbox.contract.common.REQUEST_ID_HEADER
import com.guturner.longbox.domain.logging.constants.ApiCallAuth
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.logging.entities.LoggedApiCall
import com.guturner.longbox.domain.logging.entities.LoggedBody
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.util.AttributeKey
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Writes every request to the Longbox server to the app's log, with what was sent and what came back (#155). A request
 * that worked is a debug line, one the server refused a warning, and one that failed or got no answer an error.
 */
internal class ApiCallLog(
    private val json: Json,
    /** Whether signed-in requests carry a cookie, which the browser adds where the app can't see it. */
    private val usesCookies: Boolean,
) {
    /** Has [client] note what each request looks like as it leaves. After its other plugins, so it sees what they add. */
    fun watch(client: HttpClient) = client.plugin(HttpSend).intercept { request ->
        request.attributes.getOrNull(OUTGOING)?.leaves(request)
        execute(request)
    }

    /** Sends a request with [client], and logs it. A [isProbe] that works isn't logged: it runs all day. */
    suspend fun send(
        client: HttpClient,
        isProbe: Boolean = false,
        block: HttpRequestBuilder.() -> Unit,
    ): HttpResponse {
        val outgoing = Outgoing()
        val response = try {
            client.request {
                attributes.put(OUTGOING, outgoing)
                header(REQUEST_ID_HEADER, outgoing.requestId)
                block()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logUnanswered(outgoing, e, isProbe)
            throw e
        }
        if (!isProbe || !response.status.isSuccess()) logAnswered(outgoing, response)
        return response
    }

    /** An answer that arrived but wasn't what the app expects, usually a server and an app of different ages. */
    fun logUnreadable(
        response: HttpResponse,
        cause: Exception,
    ) {
        val call = response.call.attributes.getOrNull(OUTGOING)?.answered
        val where = call?.let { "${it.method} ${pathOf(it.url)}" } ?: "a request"
        AppLogger.error(
            TAG,
            "Couldn't read the answer to $where",
            fieldsOf(
                "requestId" to call?.requestId,
                // The message quotes the JSON it choked on.
                "exception" to LogRedactor.body(describe(cause)),
                "hint" to "The server and this app may be different versions",
            ),
            call,
        )
    }

    private suspend fun logAnswered(
        outgoing: Outgoing,
        response: HttpResponse,
    ) {
        val status = response.status.value
        val worked = response.status.isSuccess()
        val body = if (worked && outgoing.isSignIn) LoggedBody(SIGN_IN_BODY) else previewOf(response)
        val error = body?.takeIf { !worked && !it.isTruncated }?.let { runCatching { json.decodeFromString<ApplicationErrorDto>(it.text) }.getOrNull() }
        val call = outgoing.asLoggedCall().copy(
            status = status,
            responseHeaders = RESPONSE_HEADERS.mapNotNull { name -> response.headers[name]?.let { name to it } }.toMap(),
            responseBody = body,
        )
        outgoing.answered = call
        val message = "${call.method} ${pathOf(call.url)} → $status in ${call.durationMillis} ms" + error?.let { ": ${it.message}" }.orEmpty()
        val fields = fieldsOf(
            "requestId" to call.requestId,
            "status" to status,
            "durationMs" to call.durationMillis,
            "attempts" to outgoing.attempts.takeIf { it > 1 },
            "error" to error?.code,
            "retryAfterSeconds" to (error?.retryAfterSeconds ?: response.headers[HttpHeaders.RetryAfter]),
            "hint" to ApiCallHints.forStatus(status, error?.code).takeUnless { worked },
        )
        when {
            worked -> AppLogger.debug(TAG, message, fields, call)
            status < SERVER_ERRORS -> AppLogger.warn(TAG, message, fields, call)
            else -> AppLogger.error(TAG, message, fields, call)
        }
    }

    private fun logUnanswered(
        outgoing: Outgoing,
        cause: Exception,
        isProbe: Boolean,
    ) {
        val call = outgoing.asLoggedCall()
        val description = describe(cause)
        val message = "${call.method} ${pathOf(call.url)} got no answer in ${call.durationMillis} ms"
        val fields = fieldsOf(
            "requestId" to call.requestId,
            "durationMs" to call.durationMillis,
            "attempts" to outgoing.attempts.takeIf { it > 1 },
            "exception" to description,
            "hint" to ApiCallHints.forException(description),
        )
        // Being away from home is ordinary, and the probe says so every half minute.
        if (isProbe) AppLogger.warn(TAG, message, fields, call) else AppLogger.error(TAG, message, fields, call)
    }

    /** The start of the answer's body. The client keeps the whole of it, so whoever asked can still read it. */
    private suspend fun previewOf(response: HttpResponse): LoggedBody? {
        val type = response.contentType()
        if (type != null && type.contentType != "text" && type.contentSubtype != "json") return LoggedBody("(${type.withoutParameters()}, not kept)")
        val bytes = try {
            response.bodyAsChannel().readRemaining(MAX_BODY + 1L).readByteArray()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        if (bytes.isEmpty()) return null
        return keep(bytes.decodeToString())
    }

    /** What's known of a request on its way out. */
    private inner class Outgoing {
        @OptIn(ExperimentalUuidApi::class)
        val requestId = Uuid.random().toString()
        private val started = TimeSource.Monotonic.markNow()
        private var method = "?"
        private var url = ""
        private var headers = emptyMap<String, String>()
        private var body: LoggedBody? = null
        private var auth = ApiCallAuth.NONE

        /** More than 1 when an expired token was refreshed on the way. */
        var attempts = 0
            private set

        /** Set once it's been answered. */
        var answered: LoggedApiCall? = null

        val isSignIn: Boolean get() = "/auth/" in url

        fun leaves(request: HttpRequestBuilder) {
            attempts++
            method = request.method.value
            url = LogRedactor.url(request.url.buildString())
            val content = request.body as? OutgoingContent
            val type = request.headers[HttpHeaders.ContentType] ?: content?.contentType?.toString()
            headers = REQUEST_HEADERS.mapNotNull { name -> request.headers[name]?.let { name to it } }.toMap() +
                listOfNotNull(type?.let { HttpHeaders.ContentType to it })
            body = (content as? TextContent)?.let { if (isSignIn) LoggedBody(SIGN_IN_BODY) else keep(it.text) }
            auth = when {
                request.headers[HttpHeaders.Authorization] != null -> ApiCallAuth.BEARER
                usesCookies -> ApiCallAuth.COOKIE
                else -> ApiCallAuth.NONE
            }
        }

        fun asLoggedCall() = LoggedApiCall(requestId, method, url, started.elapsedNow().inWholeMilliseconds, headers, body, auth)
    }

    private fun keep(text: String): LoggedBody = if (text.length <= MAX_BODY) {
        LoggedBody(LogRedactor.body(text))
    } else {
        // The cut can fall inside a character, which then decodes to a replacement mark.
        LoggedBody(LogRedactor.body(text.take(MAX_BODY).trimEnd('\uFFFD')), isTruncated = true)
    }

    private fun pathOf(url: String): String = runCatching { Url(url).encodedPathAndQuery }.getOrDefault(url)

    /** "ConnectException: Connection refused", with what caused it, if that says more. */
    private fun describe(cause: Throwable): String = generateSequence(cause) { it.cause }
        .take(MAX_CAUSES)
        .map { "${it::class.simpleName}: ${it.message.orEmpty().take(MAX_MESSAGE)}" }
        .distinct()
        .joinToString(" ← ")

    private fun fieldsOf(vararg fields: Pair<String, Any?>): Map<String, String> =
        fields.mapNotNull { (name, value) -> value?.let { name to it.toString() } }.toMap()

    private companion object {
        const val TAG = "API"
        const val SERVER_ERRORS = 500

        /** Enough of a body to see what's wrong with it, and little enough to keep a thousand. */
        const val MAX_BODY = 10_000
        const val MAX_CAUSES = 3
        const val MAX_MESSAGE = 300
        const val SIGN_IN_BODY = "(not kept: it's about signing in)"
        val OUTGOING = AttributeKey<Outgoing>("LongboxOutgoingCall")

        /** The only headers kept. Listed, so a new one that holds a secret isn't logged by default. */
        val REQUEST_HEADERS = listOf(REQUEST_ID_HEADER, CSRF_HEADER, HttpHeaders.Accept)
        val RESPONSE_HEADERS = listOf(HttpHeaders.ContentType, HttpHeaders.ContentLength, HttpHeaders.Date, HttpHeaders.RetryAfter, REQUEST_ID_HEADER)
    }
}
