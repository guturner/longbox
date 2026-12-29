package com.guturner.longbox.server.session.rest

import com.guturner.longbox.contract.common.API_V1
import com.guturner.longbox.contract.common.ApplicationErrorDto
import com.guturner.longbox.contract.session.dtos.ServerInfoResponse
import com.guturner.longbox.contract.session.dtos.SignInCodeRequest
import com.guturner.longbox.server.session.services.BrowserSignInService
import com.guturner.longbox.server.session.services.ServerIdentityService
import com.guturner.longbox.server.session.services.SignInStart
import io.ktor.http.Cookie
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/** One sign-in is four requests, and it's a person clicking, so it isn't held to the token endpoints' limit. */
val SIGN_IN_RATE_LIMIT = RateLimitName("sign-in")

/** Ties a sign-in to the browser that started it. */
const val SIGN_IN_COOKIE = "lb_sign_in"

private const val SIGN_IN = "$API_V1/auth/sign-in"
private const val CALLBACK = "$SIGN_IN/google"

/** Signing in with a browser, through the server's own Google client (FIX-103). See [BrowserSignInService] for the steps. */
fun Route.browserSignInRoutes(
    signIn: BrowserSignInService,
    identity: ServerIdentityService,
    address: PublicAddress,
) {
    rateLimit(SIGN_IN_RATE_LIMIT) {
        get("$API_V1/server") { call.respond(ServerInfoResponse(identity.serverId(), signIn.isReady)) }

        route(SIGN_IN) {
            get {
                val query = call.request.queryParameters
                val serverUrl = address.of(call)
                val start = signIn.start(
                    appChallenge = query["challenge"].orEmpty(),
                    appState = query["state"].orEmpty(),
                    returnTo = query["return_to"].orEmpty(),
                    serverUrl = serverUrl,
                    callbackPath = CALLBACK,
                )
                when (start) {
                    SignInStart.NotSetUp -> call.respondText(NOT_SET_UP, status = HttpStatusCode.ServiceUnavailable)

                    SignInStart.BadRequest -> call.respondText(START_AGAIN, status = HttpStatusCode.BadRequest)

                    is SignInStart.Page -> {
                        call.response.cookies.append(signInCookie(start.state, serverUrl))
                        call.respondRedirect(start.googleUrl)
                    }
                }
            }

            get("google") {
                val query = call.request.queryParameters
                val backToTheApp = signIn.finish(query["state"], browserState = call.request.cookies[SIGN_IN_COOKIE], code = query["code"])
                call.response.cookies.append(signInCookie("", address.of(call)))
                if (backToTheApp != null) call.respondRedirect(backToTheApp) else call.respondText(START_AGAIN, status = HttpStatusCode.BadRequest)
            }

            post {
                val request = call.receive<SignInCodeRequest>()
                val tokens = signIn.exchange(request.code, request.verifier)
                    ?: return@post call.respond(HttpStatusCode.Unauthorized, ApplicationErrorDto("invalid_code", "That sign-in has expired. Please try again."))
                call.respondTokens(tokens, asCookies = request.client == "web")
            }
        }
    }
}

/** Lax, not Strict: it has to come back when Google sends the browser here. An empty [state] clears it. */
private fun signInCookie(
    state: String,
    serverUrl: String,
) = Cookie(
    name = SIGN_IN_COOKIE,
    value = state,
    maxAge = if (state.isEmpty()) 0 else SIGN_IN_COOKIE_SECONDS,
    path = SIGN_IN,
    secure = serverUrl.startsWith("https://"),
    httpOnly = true,
    extensions = mapOf("SameSite" to "Lax"),
)

private const val SIGN_IN_COOKIE_SECONDS = 10 * 60
private const val START_AGAIN = "This sign-in link has expired. Go back to Longbox and sign in again."
private const val NOT_SET_UP =
    "This Longbox server isn't set up for signing in yet. Whoever runs it needs to give it a Google client id and secret: see docs/SIGN-IN.md."
