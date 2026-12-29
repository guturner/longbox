package com.guturner.longbox.server.session.clients.google

import com.guturner.longbox.server.common.CredentialGuard
import com.guturner.longbox.server.common.GoogleClientConfig
import com.guturner.longbox.server.session.ports.GoogleSignInPage
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Parameters
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.io.IOException

/**
 * OAuth 2.0's authorization code flow with Google, as the server's own web client: with a client secret, and with PKCE,
 * which RFC 9700 §2.1.1 asks of every client. Null [config] leaves browser sign-in off.
 */
class GoogleOAuthClient(
    private val config: GoogleClientConfig?,
    private val http: HttpClient = defaultHttpClient(),
) : GoogleSignInPage {
    private val log = LoggerFactory.getLogger(GoogleOAuthClient::class.java)
    private val guard = CredentialGuard("Google sign-in")

    override val isReady: Boolean get() = config != null && guard.reason == null

    override fun url(
        redirectUri: String,
        state: String,
        codeChallenge: String,
    ): String = URLBuilder(SIGN_IN_PAGE).apply {
        parameters.append("client_id", checkNotNull(config).clientId)
        parameters.append("redirect_uri", redirectUri)
        parameters.append("response_type", "code")
        parameters.append("scope", "openid email profile")
        parameters.append("code_challenge", codeChallenge)
        parameters.append("code_challenge_method", "S256")
        parameters.append("state", state)
        parameters.append("prompt", "select_account")
    }.buildString()

    override suspend fun idTokenFor(
        code: String,
        redirectUri: String,
        codeVerifier: String,
    ): String? {
        val client = config?.takeIf { isReady } ?: return null
        return try {
            val response = http.submitForm(
                url = TOKENS,
                formParameters = Parameters.build {
                    append("code", code)
                    append("client_id", client.clientId)
                    append("client_secret", client.clientSecret)
                    append("code_verifier", codeVerifier)
                    append("redirect_uri", redirectUri)
                    append("grant_type", "authorization_code")
                },
            )
            val answer = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            if (response.status.isSuccess()) return answer["id_token"]?.jsonPrimitive?.content
            val error = answer["error"]?.jsonPrimitive?.content
            // The secret is wrong or revoked, so every later try would be refused too.
            if (error in
                REFUSED_CLIENT
            ) {
                guard.reject("$error: check GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET")
            } else {
                log.warn("Google refused a sign-in: {}", error)
            }
            null
        } catch (e: IOException) {
            log.warn("Google sign-in failed: {}", e.javaClass.simpleName)
            null
        } catch (e: IllegalArgumentException) {
            log.warn("Google's sign-in answer made no sense: {}", e.javaClass.simpleName)
            null
        }
    }

    companion object {
        private const val SIGN_IN_PAGE = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKENS = "https://oauth2.googleapis.com/token"
        private val REFUSED_CLIENT = setOf("invalid_client", "unauthorized_client")

        fun defaultHttpClient() = HttpClient(OkHttp) {
            install(HttpTimeout) { requestTimeoutMillis = 10_000 }
        }
    }
}
