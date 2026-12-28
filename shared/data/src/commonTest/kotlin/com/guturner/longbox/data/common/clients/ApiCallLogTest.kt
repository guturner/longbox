package com.guturner.longbox.data.common.clients

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.REQUEST_ID_HEADER
import com.guturner.longbox.contract.session.dtos.SignInCodeRequest
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.data.common.stores.TokenStore
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.logging.constants.ApiCallAuth
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.http.takeFrom
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the app's log says of each request to the server (#155). The log is process-wide, so these look at new entries. */
class ApiCallLogTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val requests = mutableListOf<HttpRequestData>()
    private var server: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { respond("[1,2]", HttpStatusCode.OK, json) }

    private val tokens = object : TokenStore {
        var stored: StoredTokens? = StoredTokens("access-s3cret", "refresh-s3cret")
        override suspend fun load() = stored
        override suspend fun save(tokens: StoredTokens) {
            stored = tokens
        }
        override suspend fun clear() {
            stored = null
        }
    }

    private val engine = MockEngine { request ->
        requests += request
        server(request)
    }
    private val client = LongboxApiClient(engine, "http://longbox.test", SessionTransport.Bearer(tokens))

    private suspend fun logged(action: suspend () -> Unit): List<AppLoggerEntry> {
        val last = AppLogger.logEntryFlow.value.lastOrNull()?.id ?: 0
        action()
        return AppLogger.logEntryFlow.value.filter { it.id > last }
    }

    @Test
    fun testARequestThatWorksIsLoggedWithBothBodiesAndItsAnswerCanStillBeRead() = runTest {
        // When
        var answer: Result<List<Int>>? = null
        val entry = logged {
            answer = client.get<List<Int>> {
                method = HttpMethod.Post
                url.takeFrom("$API_V1/numbers?from=1")
                contentType(ContentType.Application.Json)
                setBody(ApplicationErrorDto("sent", "a body"))
            }
        }.single()

        // Then
        assertEquals(listOf(1, 2), assertIs<Result.Success<List<Int>>>(answer).value)
        assertEquals('D', entry.logLevel)
        assertTrue(entry.message.startsWith("POST /api/v1/numbers?from=1 → 200 in "), entry.message)
        val call = assertNotNull(entry.apiCall)
        assertEquals("http://longbox.test/api/v1/numbers?from=1", call.url)
        assertEquals("""{"code":"sent","message":"a body"}""", call.requestBody?.text)
        assertEquals("[1,2]", call.responseBody?.text)
        assertEquals("application/json", call.requestHeaders[HttpHeaders.ContentType])
        assertEquals(ApiCallAuth.BEARER, call.auth)
    }

    @Test
    fun testTheServerGetsTheIdTheLogHas() = runTest {
        // When
        val entry = logged { client.send { url.takeFrom("$API_V1/containers") } }.single()

        // Then
        assertEquals(requests.single().headers[REQUEST_ID_HEADER], entry.fields["requestId"])
        assertEquals(entry.fields["requestId"], entry.apiCall?.requestId)
    }

    @Test
    fun testARefusalSaysWhyAndForHowLong() = runTest {
        // Given
        server = { respond("""{"code":"rate_limited","message":"Catalog is busy","retryAfterSeconds":30}""", HttpStatusCode.TooManyRequests, json) }

        // When
        val entry = logged { client.send { url.takeFrom("$API_V1/releases") } }.single()

        // Then
        assertEquals('W', entry.logLevel)
        assertTrue(entry.message.endsWith(": Catalog is busy"), entry.message)
        assertEquals(listOf("429", "rate_limited", "30"), listOf("status", "error", "retryAfterSeconds").map { entry.fields[it] })
        assertTrue("API Monitor" in entry.fields.getValue("hint"))
    }

    @Test
    fun testEveryKindOfFailureGetsItsHint() {
        // Then: what the server says for itself, against what something in front of it says
        assertTrue("signed in" in ApiCallHints.forStatus(401, null)!!)
        assertTrue("Metron" in ApiCallHints.forStatus(401, "unauthorized")!!)
        assertTrue("header" in ApiCallHints.forStatus(403, "csrf")!!)
        assertTrue("ALLOWED_GOOGLE_EMAILS" in ApiCallHints.forStatus(403, null)!!)
        assertTrue("older" in ApiCallHints.forStatus(404, null)!!)
        assertNull(ApiCallHints.forStatus(404, "not_found"))
        assertTrue("request id" in ApiCallHints.forStatus(500, "internal")!!)
        assertTrue("in front" in ApiCallHints.forStatus(502, null)!!)
        assertTrue("catalog" in ApiCallHints.forStatus(502, "upstream_error")!!)
        assertTrue("database" in ApiCallHints.forStatus(503, null)!!)
        assertNull(ApiCallHints.forStatus(400, "bad_request"))
        listOf(
            "UnknownHostException: nas" to "address",
            "HttpRequestTimeoutException: x" to "in time",
            "SSLHandshakeException: x" to "certificate",
            "UnknownServiceException: CLEARTEXT communication not permitted" to "https",
            "ConnectException: Connection refused" to "listening",
            "Error: Failed to fetch" to "network",
        ).forEach { (exception, hint) -> assertTrue(hint in ApiCallHints.forException(exception)!!, exception) }
        assertNull(ApiCallHints.forException("IllegalStateException: boom"))
    }

    @Test
    fun testNoAnswerIsAnErrorWithItsCause() = runTest {
        // Given
        server = { throw IllegalStateException("Couldn't connect", IllegalArgumentException("Connection refused")) }

        // When
        var result: Result<*>? = null
        val entry = logged { result = client.send { url.takeFrom("$API_V1/containers") } }.single()

        // Then
        assertEquals(ApplicationError.Offline, assertIs<Result.Failure>(result).error)
        assertEquals('E', entry.logLevel)
        assertTrue("GET /api/v1/containers got no answer" in entry.message, entry.message)
        assertTrue("Connection refused" in entry.fields.getValue("exception"))
        assertNull(entry.apiCall?.status)
    }

    @Test
    fun testTheReachabilityProbeIsOnlyLoggedWhenItFails() = runTest {
        // Then
        assertEquals(emptyList(), logged { assertTrue(client.isServerReachable()) })

        // When: the server is up, but not its database; then it's gone
        server = { respond("""{"status":"database unavailable"}""", HttpStatusCode.ServiceUnavailable, json) }
        val down = logged { assertFalse(client.isServerReachable()) }.single()
        server = { error("gone") }
        val gone = logged { assertFalse(client.isServerReachable()) }.single()

        // Then
        assertEquals("503", down.fields["status"])
        assertEquals("""{"status":"database unavailable"}""", down.apiCall?.responseBody?.text)
        assertEquals('W', gone.logLevel)
    }

    @Test
    fun testNothingSecretReachesTheLog() = runTest {
        // Given: a sign-in, an expired token refreshed on the way, and an answer about the account
        server = { request ->
            when {
                request.url.encodedPath.endsWith("/auth/refresh") || request.url.encodedPath.endsWith("/auth/sign-in") ->
                    respond("""{"accessToken":"new-s3cret","accessTokenExpiresInSeconds":900,"refreshToken":"newer-s3cret"}""", HttpStatusCode.OK, json)

                request.headers[HttpHeaders.Authorization] == "Bearer new-s3cret" ->
                    respond("""{"email":"s3cret@example.com","apiKey":"s3cret","title":"Batman"}""", HttpStatusCode.OK, json)

                else -> respond("", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.WWWAuthenticate, "Bearer"))
            }
        }

        // When
        val entries = logged {
            client.signIn(SignInCodeRequest("code-s3cret", "verifier-s3cret", "native"))
            assertIs<Result.Success<*>>(client.send { url.takeFrom("$API_V1/collection?token=s3cret") })
        }

        // Then: what's safe is still there
        assertFalse(entries.any { "s3cret" in it.toString() || "s3cret" in it.apiCall?.toCurl().orEmpty() }, "$entries")
        assertTrue(entries.any { "Batman" in it.apiCall?.responseBody?.text.orEmpty() })
        assertEquals("2", entries.last().fields["attempts"])
    }

    @Test
    fun testSecretsAreTakenOutOfJsonCutShortToo() {
        assertEquals("""{"a":1,"refreshToken":"<redacted>"""", LogRedactor.body("""{"a":1,"refreshToken":"abc"""))
        assertEquals("""{"apiKey":"<redacted>","title":"The \"Token\""}""", LogRedactor.body("""{"apiKey" : "a\"b","title":"The \"Token\""}"""))
    }

    @Test
    fun testALongBodyIsCutShortAndABinaryOneLeftOut() = runTest {
        // Given
        server = { respond("[" + "1,".repeat(20_000) + "1]", HttpStatusCode.OK, json) }

        // When
        var numbers: Result<List<Int>>? = null
        val long = logged { numbers = client.get<List<Int>> { url.takeFrom("$API_V1/numbers") } }.single().apiCall?.responseBody
        server = { respond(byteArrayOf(1, 2, 3), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png")) }
        val image = logged { client.send { url.takeFrom("$API_V1/image") } }.single().apiCall?.responseBody

        // Then: the app still gets it whole
        assertEquals(20_001, assertIs<Result.Success<List<Int>>>(numbers).value.size)
        assertEquals(true, long?.isTruncated)
        assertEquals(10_000, long?.text?.length)
        assertEquals("(image/png, not kept)", image?.text)
    }

    @Test
    fun testAnAnswerTheAppCannotReadIsLoggedWithTheRequest() = runTest {
        // Given
        server = { respond("""{"not":"a list"}""", HttpStatusCode.OK, json) }

        // When
        var result: Result<List<Int>>? = null
        val entries = logged { result = client.get<List<Int>> { url.takeFrom("$API_V1/numbers") } }

        // Then
        assertIs<Result.Failure>(result)
        val error = entries.last()
        assertEquals("Couldn't read the answer to GET /api/v1/numbers", error.message)
        assertEquals("""{"not":"a list"}""", error.apiCall?.responseBody?.text)
    }
}
