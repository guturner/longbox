package com.guturner.longbox.data.common.clients

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.common.CSRF_HEADER
import com.guturner.longbox.contract.session.dtos.RefreshRequest
import com.guturner.longbox.contract.session.dtos.ServerInfoResponse
import com.guturner.longbox.contract.session.dtos.SignInCodeRequest
import com.guturner.longbox.contract.session.dtos.TokenResponse
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.plugin
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile

/**
 * The one place that knows HTTP. Native clients use bearer tokens with automatic refresh
 * (Ktor Auth plugin); the web client relies on same-origin HttpOnly cookies and refreshes on 401.
 */
class LongboxApiClient(
    private val engine: HttpClientEngine,
    val baseUrl: String,
    private val transport: SessionTransport,
) {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private val callLog = ApiCallLog(json, usesCookies = transport is SessionTransport.CookieSession)

    /** Set by the session repository; invoked when the server rejects the session for good. */
    var onSessionExpired: (() -> Unit)? = null

    /** Web only: one refresh at a time, and how many have finished, so a burst of 401s shares one. */
    private val cookieRefreshMutex = Mutex()

    @Volatile
    private var cookieRefreshes = 0
    private var lastCookieRefreshWorked = false

    /** Unauthenticated client used for sign-in and refresh, so refresh can't recurse. */
    private val plain = HttpClient(engine) { common() }.also(callLog::watch)

    val httpClient: HttpClient = HttpClient(engine) {
        common()
        if (transport is SessionTransport.Bearer) {
            install(Auth) {
                bearer {
                    loadTokens { transport.store.load()?.let { BearerTokens(it.accessToken, it.refreshToken) } }
                    refreshTokens {
                        val refresh = oldTokens?.refreshToken ?: return@refreshTokens null
                        val response = callLog.send(plain) {
                            method = HttpMethod.Post
                            url.takeFrom("$API_V1/auth/refresh")
                            markAsRefreshTokenRequest()
                            contentType(ContentType.Application.Json)
                            setBody(RefreshRequest(refresh))
                        }
                        if (!response.status.isSuccess()) {
                            transport.store.clear()
                            return@refreshTokens null
                        }
                        val tokens = response.body<TokenResponse>()
                        transport.store.save(StoredTokens(tokens.accessToken, tokens.refreshToken))
                        BearerTokens(tokens.accessToken, tokens.refreshToken)
                    }
                    sendWithoutRequest { true }
                }
            }
        }
    }.also(callLog::watch)

    private fun HttpClientConfig<*>.common() {
        expectSuccess = false
        install(ContentNegotiation) { json(json) }
        install(HttpTimeout) {
            connectTimeoutMillis = 5_000
            requestTimeoutMillis = 20_000
        }
        defaultRequest {
            url(baseUrl)
            header(CSRF_HEADER, "1")
        }
    }

    /**
     * True when the home server *and its database* answer. A quick timeout keeps the app snappy
     * when roaming, where the NAS's LAN address simply doesn't route.
     */
    suspend fun isServerReachable(): Boolean = try {
        val response = callLog.send(plain, isProbe = true) {
            url.takeFrom("/healthz")
            timeout {
                requestTimeoutMillis = PROBE_TIMEOUT_MS
                connectTimeoutMillis = PROBE_TIMEOUT_MS
            }
        }
        response.status == HttpStatusCode.OK
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        false
    }

    /** Sends a request, refreshing the cookie session once on 401 for the web client. */
    suspend fun send(block: HttpRequestBuilder.() -> Unit): Result<HttpResponse> = try {
        val refreshesBefore = cookieRefreshes
        var response = callLog.send(httpClient, block = block)
        if (response.status == HttpStatusCode.Unauthorized && transport is SessionTransport.CookieSession) {
            if (refreshCookieSession(refreshesBefore)) response = callLog.send(httpClient, block = block)
        }
        if (response.status == HttpStatusCode.Unauthorized) onSessionExpired?.invoke()
        if (response.status.isSuccess()) {
            Result.Success(response)
        } else {
            Result.Failure(asError(response))
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Result.Failure(ApplicationError.Offline)
    }

    /**
     * A client for the image loader. On the web, covers come through the server's image proxy, which
     * needs the session cookie too: a cover that gets a 401 shares the API's refresh, then tries again,
     * instead of staying blank until the page is reloaded (FIX-66). Native clients load covers straight
     * from the catalog's CDN, which needs no session.
     */
    fun newImageHttpClient(): HttpClient = HttpClient(engine).also { client ->
        if (transport is SessionTransport.CookieSession) {
            client.plugin(HttpSend).intercept { request ->
                val refreshesBefore = cookieRefreshes
                val call = execute(request)
                if (call.response.status == HttpStatusCode.Unauthorized && refreshCookieSession(refreshesBefore)) execute(request) else call
            }
        }
    }

    /**
     * Refreshes the web session after a request sent when [refreshesBefore] refreshes had finished got
     * a 401. Requests that were already out when another refresh finished just try again with its
     * cookies: the server's refresh cookie is single-use, and presenting a spent one long after looks
     * like theft and signs the browser out (FIX-66).
     */
    private suspend fun refreshCookieSession(refreshesBefore: Int): Boolean = cookieRefreshMutex.withLock {
        if (cookieRefreshes != refreshesBefore) return@withLock lastCookieRefreshWorked
        lastCookieRefreshWorked = callLog.send(plain) {
            method = HttpMethod.Post
            url.takeFrom("$API_V1/auth/refresh")
        }.status.isSuccess()
        cookieRefreshes++
        lastCookieRefreshWorked
    }

    suspend inline fun <reified T> get(crossinline block: HttpRequestBuilder.() -> Unit): Result<T> = when (val result = send { block() }) {
        is Result.Success -> try {
            Result.Success(result.value.body<T>())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logUnreadable(result.value, e)
            Result.Failure(ApplicationError.Unexpected("Unexpected response format from server"))
        }

        is Result.Failure -> result
    }

    @PublishedApi
    internal fun logUnreadable(
        response: HttpResponse,
        cause: Exception,
    ) = callLog.logUnreadable(response, cause)

    /** Asks the server which one it is, and whether it can sign people in (FIX-103). Never sends a session along. */
    suspend fun serverInfo(): Result<ServerInfoResponse> {
        val response = try {
            callLog.send(plain) { url.takeFrom("$API_V1/server") }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return Result.Failure(ApplicationError.Offline)
        }
        if (!response.status.isSuccess()) return Result.Failure(asError(response))
        return try {
            Result.Success(response.body())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // It answered, though not as Longbox does: a server from before FIX-103 sends its web page.
            Result.Failure(ApplicationError.NotFound)
        }
    }

    suspend fun signIn(request: SignInCodeRequest): HttpResponse = callLog.send(plain) {
        method = HttpMethod.Post
        url.takeFrom("$API_V1/auth/sign-in")
        contentType(ContentType.Application.Json)
        setBody(request)
    }

    suspend fun logout(tokens: StoredTokens?) {
        runCatching {
            callLog.send(plain) {
                method = HttpMethod.Post
                url.takeFrom("$API_V1/auth/logout")
                tokens?.let { header(HttpHeaders.Authorization, "Bearer ${it.refreshToken}") }
            }
        }
    }

    private suspend fun asError(response: HttpResponse): ApplicationError {
        val body = runCatching { response.body<ApplicationErrorDto>() }.getOrNull()
        return when (response.status) {
            HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden -> ApplicationError.Unauthorized
            HttpStatusCode.NotFound -> ApplicationError.NotFound
            HttpStatusCode.BadRequest -> ApplicationError.InvalidInput(body?.message ?: "The server didn't accept that request.")
            HttpStatusCode.TooManyRequests -> ApplicationError.RateLimited(body?.retryAfterSeconds)
            HttpStatusCode.BadGateway, HttpStatusCode.ServiceUnavailable, HttpStatusCode.GatewayTimeout -> ApplicationError.Offline
            else -> ApplicationError.Unexpected(body?.message ?: "HTTP ${response.status.value}")
        }
    }

    private companion object {
        const val PROBE_TIMEOUT_MS = 3_000L
    }
}
