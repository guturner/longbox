package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.server.common.EbayConfig
import com.guturner.longbox.server.marketplace.clients.ebay.dtos.EbayTokenResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.basicAuth
import io.ktor.client.request.forms.submitForm
import io.ktor.http.HttpStatusCode
import io.ktor.http.parameters
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.io.IOException
import java.time.Duration
import java.time.Instant

/**
 * eBay application access tokens (client credentials grant). A token lasts about two hours and eBay allows
 * 1,000 mints a day, so one is cached and shared, and replaced a few minutes before it expires.
 *
 * A 400 or 401 from the token endpoint means the keys are wrong or the keyset is disabled: [guard] switches
 * eBay off rather than asking again. A network failure waits [retryAfterFailure] before the next attempt.
 */
class EbayTokenProvider(
    private val config: EbayConfig,
    private val http: HttpClient,
    private val guard: EbayCredentialGuard,
    private val now: () -> Instant = Instant::now,
    private val retryAfterFailure: Duration = Duration.ofMinutes(1),
) {
    private val log = LoggerFactory.getLogger(EbayTokenProvider::class.java)
    private val lock = Mutex()
    private var token: String? = null
    private var expiresAt: Instant = Instant.EPOCH
    private var nextAttemptAt: Instant = Instant.EPOCH

    suspend fun token(): Result<String> = lock.withLock {
        guard.reason?.let { return Result.Failure(EbayErrors.credentialsRejected()) }
        val cached = token
        if (cached != null && now().isBefore(expiresAt)) return Result.Success(cached)
        if (now().isBefore(nextAttemptAt)) return Result.Failure(EbayErrors.unreachable())
        mint()
    }

    /** Called when eBay refuses a token it gave us: the next [token] call mints a fresh one. */
    suspend fun invalidate() = lock.withLock {
        token = null
        expiresAt = Instant.EPOCH
    }

    private suspend fun mint(): Result<String> {
        val response = try {
            http.submitForm(
                url = config.tokenUrl,
                formParameters = parameters {
                    append("grant_type", "client_credentials")
                    append("scope", BROWSE_SCOPE)
                },
            ) { basicAuth(config.clientId, config.clientSecret) }
        } catch (e: IOException) {
            log.warn("eBay token request failed: {}", e.javaClass.simpleName)
            nextAttemptAt = now().plus(retryAfterFailure)
            return Result.Failure(EbayErrors.unreachable())
        }
        return when {
            response.status.value in 200..299 -> {
                val minted = response.body<EbayTokenResponse>()
                token = minted.accessToken
                expiresAt = now().plusSeconds((minted.expiresInSeconds - EXPIRY_MARGIN_SECONDS).coerceAtLeast(0))
                Result.Success(minted.accessToken)
            }

            response.status == HttpStatusCode.BadRequest || response.status == HttpStatusCode.Unauthorized -> {
                guard.reject("token endpoint said HTTP ${response.status.value}")
                Result.Failure(EbayErrors.credentialsRejected())
            }

            else -> {
                log.warn("eBay token endpoint returned HTTP {}", response.status.value)
                nextAttemptAt = now().plus(retryAfterFailure)
                Result.Failure(EbayErrors.unreachable())
            }
        }
    }

    companion object {
        /** The public-data scope every Browse API search needs. */
        const val BROWSE_SCOPE = "https://api.ebay.com/oauth/api_scope"
        private const val EXPIRY_MARGIN_SECONDS = 300L
    }
}
