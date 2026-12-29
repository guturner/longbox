package com.guturner.longbox.data.session.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.session.dtos.SignInCodeRequest
import com.guturner.longbox.contract.session.dtos.TokenResponse
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.constants.LocalStoreKeys
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.data.common.stores.KeyValueStore
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.session.repositories.SessionRepository
import io.ktor.client.call.body
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import io.ktor.http.parseQueryString
import io.ktor.http.takeFrom
import io.ktor.util.generateNonceSuspend
import io.ktor.util.sha256
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

class LongboxApiSessionRepository(
    private val apiClient: LongboxApiClient,
    private val transport: SessionTransport,
    private val store: KeyValueStore,
) : SessionRepository {

    private val signedIn = MutableStateFlow(false)
    override val isSignedIn: StateFlow<Boolean> = signedIn.asStateFlow()

    init {
        // Any 401 that survives a refresh attempt means the session is gone: show sign-in again.
        apiClient.onSessionExpired = {
            if (signedIn.value) AppLogger.warn("Session", "The server ended the session: sign in again")
            signedIn.value = false
        }
    }

    override suspend fun restoreSession(): Boolean {
        val ok = when (transport) {
            // Roaming (server unreachable) with stored tokens still counts as signed in: the app runs from cache.
            is SessionTransport.Bearer -> transport.store.load() != null &&
                apiClient.send { url.takeFrom("$API_V1/auth/me") }.let { it is Result.Success || (it as Result.Failure).error == ApplicationError.Offline }

            SessionTransport.CookieSession -> apiClient.send { url.takeFrom("$API_V1/auth/me") } is Result.Success
        }
        signedIn.value = ok
        return ok
    }

    override suspend fun startSignIn(returnTo: String): Result<String> {
        when (val info = apiClient.serverInfo()) {
            is Result.Failure -> return Result.Failure(if (info.error == ApplicationError.NotFound) ApplicationError.InvalidInput(OLD_SERVER) else info.error)
            is Result.Success -> if (!info.value.signInReady) return Result.Failure(ApplicationError.InvalidInput(NOT_SET_UP))
        }
        // The challenge is sent now and the verifier only once the browser is back, so whoever sees one can't use it (PKCE).
        val pending = PendingSignIn(state = generateNonceSuspend(SECRET_LENGTH), verifier = generateNonceSuspend(SECRET_LENGTH))
        store.write(LocalStoreKeys.PENDING_SIGN_IN, Json.encodeToString(PendingSignIn.serializer(), pending))
        val page = URLBuilder(apiClient.baseUrl + SIGN_IN_PAGE).apply {
            parameters.append("challenge", challengeOf(pending.verifier))
            parameters.append("state", pending.state)
            parameters.append("return_to", returnTo)
        }
        return Result.Success(page.buildString())
    }

    override suspend fun finishSignIn(returnedTo: String): Result<Unit> {
        val answer = parseQueryString(returnedTo.substringAfter('?', "").substringBefore('#'))
        val pending = store.read(LocalStoreKeys.PENDING_SIGN_IN)?.let { runCatching { Json.decodeFromString(PendingSignIn.serializer(), it) }.getOrNull() }
        // Not the answer to what this app asked: anyone can make a link that opens it. The one it's waiting for may still come.
        if (pending == null ||
            pending.state != answer["state"]
        ) {
            return Result.Failure(ApplicationError.InvalidInput("That sign-in has expired. Please try again."))
        }
        store.delete(LocalStoreKeys.PENDING_SIGN_IN)
        val code = answer["code"] ?: return Result.Failure(refusal(answer["error"]))
        return tradeForSession(SignInCodeRequest(code, pending.verifier, if (transport is SessionTransport.CookieSession) "web" else "native"))
    }

    private fun refusal(error: String?): ApplicationError {
        AppLogger.warn("Session", "Sign-in refused", mapOf("error" to error.orEmpty().take(MAX_ERROR)))
        return when (error) {
            "cancelled" -> ApplicationError.InvalidInput("Sign-in was cancelled.")
            "not_allowed" -> ApplicationError.Unauthorized
            else -> ApplicationError.InvalidInput("Google couldn't confirm that sign-in. Please try again.")
        }
    }

    private suspend fun tradeForSession(request: SignInCodeRequest): Result<Unit> {
        val client = request.client
        val response = try {
            apiClient.signIn(request)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return Result.Failure(ApplicationError.Offline)
        }

        if (!response.status.isSuccess()) {
            AppLogger.warn("Session", "Sign-in refused", mapOf("status" to response.status.value.toString(), "client" to client))
            return Result.Failure(ApplicationError.Unexpected("Sign-in failed"))
        }
        if (transport is SessionTransport.Bearer) {
            val tokens = response.body<TokenResponse>()
            transport.store.save(StoredTokens(tokens.accessToken, tokens.refreshToken))
        }
        signedIn.value = true
        AppLogger.info("Session", "Signed in", mapOf("client" to client))
        return Result.Success(Unit)
    }

    override suspend fun signOut() {
        val tokens = (transport as? SessionTransport.Bearer)?.store?.load()
        apiClient.logout(tokens)
        (transport as? SessionTransport.Bearer)?.store?.clear()
        signedIn.value = false
        AppLogger.info("Session", "Signed out")
    }

    /** What this app must remember while the browser is away. On the web and Android, the app may not be running then. */
    @Serializable
    private data class PendingSignIn(
        val state: String,
        val verifier: String,
    )

    private companion object {
        const val SIGN_IN_PAGE = "$API_V1/auth/sign-in"

        /** Hex digits, so 256 bits each. */
        const val SECRET_LENGTH = 64
        const val MAX_ERROR = 40
        const val OLD_SERVER = "This server needs updating before you can sign in from this version of Longbox."
        const val NOT_SET_UP =
            "This server isn't set up for signing in yet. Whoever runs it needs to set GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET (see docs/SIGN-IN.md)."

        fun challengeOf(verifier: String): String = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(sha256(verifier.encodeToByteArray()))
    }
}
