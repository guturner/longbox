package com.guturner.longbox.data.session.repositories

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.session.dtos.GoogleSignInRequest
import com.guturner.longbox.contract.session.dtos.TokenResponse
import com.guturner.longbox.data.common.clients.LongboxApiClient
import com.guturner.longbox.data.common.entities.SessionTransport
import com.guturner.longbox.data.common.entities.StoredTokens
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.logging.entities.AppLogger
import com.guturner.longbox.domain.session.repositories.SessionRepository
import io.ktor.client.call.body
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class LongboxApiSessionRepository(
    private val apiClient: LongboxApiClient,
    private val transport: SessionTransport,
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

    override suspend fun signInWithGoogle(idToken: String): Result<Unit> {
        val client = if (transport is SessionTransport.CookieSession) "web" else "native"

        val response = try {
            apiClient.signIn(GoogleSignInRequest(idToken, client))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return Result.Failure(ApplicationError.Offline)
        }

        if (!response.status.isSuccess()) {
            AppLogger.warn("Session", "Sign-in refused", mapOf("status" to response.status.value.toString(), "client" to client))
            return Result.Failure(if (response.status.value == 403) ApplicationError.Unauthorized else ApplicationError.Unexpected("Sign-in failed"))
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
}
