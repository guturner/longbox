package com.guturner.longbox.server

import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.session.entities.VerifiedGoogleUser
import com.guturner.longbox.server.session.services.SignInResult
import com.guturner.longbox.server.session.services.TokenService
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.json.Json
import java.time.Instant
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation as ClientContentNegotiation
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation as ServerContentNegotiation

/*
 * Shared setup for route tests: the server's own HTTP stack (JSON, error pages, security) around
 * the routes under test, real TokenService sessions on in-memory stores, and a JSON client.
 */

/** Same settings as Application.module, so tests see the wire format clients do. */
val apiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/** The server owner and a second allowed account, for checking users can't reach each other's data. */
class TestSessions {
    val authStore = MockAuthStore()
    val google = MockGoogleIdentityVerifier().apply {
        identities[OWNER_GOOGLE_TOKEN] = VerifiedGoogleUser("google-sub-owner", "guy@example.com", "Guy")
        identities[FRIEND_GOOGLE_TOKEN] = VerifiedGoogleUser("google-sub-friend", "friend@example.com", "Friend")
        identities[STRANGER_GOOGLE_TOKEN] = VerifiedGoogleUser("google-sub-stranger", "stranger@example.com", "Stranger")
    }
    private val authConfig = AuthConfig(googleClientIds = listOf("android-client"), allowedEmails = listOf("guy@example.com", "friend@example.com"))

    /** The server's clock; move it on to let time pass. */
    var now: Instant = Instant.now()
    val tokens = TokenService(authStore, google, authConfig, now = { now })

    suspend fun signIn(googleToken: String = OWNER_GOOGLE_TOKEN): SignInResult.Success = tokens.signInWithGoogle(googleToken) as SignInResult.Success

    companion object {
        const val OWNER_GOOGLE_TOKEN = "google-id-token-owner"
        const val FRIEND_GOOGLE_TOKEN = "google-id-token-friend"

        /** A genuine Google account that isn't on this server's allow-list. */
        const val STRANGER_GOOGLE_TOKEN = "google-id-token-stranger"
    }
}

/** Mirrors the HTTP setup in Application.module (JSON, error pages, security), then installs [routes]. */
fun ApplicationTestBuilder.longboxApi(
    tokens: TokenService,
    routes: Route.() -> Unit,
) {
    application {
        install(ServerContentNegotiation) { json(apiJson) }
        install(StatusPages) {
            exception<BadRequestException> { call, _ ->
                call.respond(HttpStatusCode.BadRequest, ApplicationErrorDto("bad_request", "Malformed request"))
            }
            exception<Throwable> { call, _ ->
                call.respond(HttpStatusCode.InternalServerError, ApplicationErrorDto("internal", "Something went wrong"))
            }
        }
        configureSecurity(tokens)
        routing { routes() }
    }
}

/** A client that sends and reads JSON like the apps do; with [accessToken], every request is signed in as a native app. */
fun ApplicationTestBuilder.jsonClient(accessToken: String? = null) = createClient {
    install(ClientContentNegotiation) { json(apiJson) }
    if (accessToken != null) defaultRequest { bearerAuth(accessToken) }
}

/** Sends [body] as JSON, typed so the serializer for [T] is used. */
inline fun <reified T> HttpRequestBuilder.jsonBody(body: T) {
    contentType(ContentType.Application.Json)
    setBody(body)
}
