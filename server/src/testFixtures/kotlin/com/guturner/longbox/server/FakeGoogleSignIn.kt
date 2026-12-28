package com.guturner.longbox.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.headersOf
import io.ktor.http.parseUrlEncodedParameters
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Google's token endpoint: trades a code for an ID token. Here the code *is* the ID token, so whoever plays the browser
 * ([signInAt]) says who signed in.
 */
class FakeGoogleSignIn {
    /** The forms the server sent. */
    val trades = CopyOnWriteArrayList<Parameters>()

    /** What Google answers instead of an ID token, such as "invalid_grant". */
    @Volatile
    var error: String? = null

    /** What Google answers instead of anything it should. */
    @Volatile
    var garbage: String? = null

    fun httpClient() = HttpClient(
        MockEngine { request ->
            val form = request.body.toByteArray().decodeToString().parseUrlEncodedParameters()
            trades += form
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when {
                garbage != null -> respond(garbage!!, HttpStatusCode.OK, json)
                error != null -> respond("""{"error":"$error"}""", HttpStatusCode.BadRequest, json)
                else -> respond("""{"id_token":"${form["code"]}","access_token":"unused"}""", HttpStatusCode.OK, json)
            }
        },
    )
}

/**
 * Plays the browser: opens the server's sign-in [page], signs in at Google as whoever [googleCode] stands for (null backs
 * out), and follows Google back. Returns the address the server then sends it to: the app's. This client must not follow
 * redirects itself.
 */
suspend fun HttpClient.signInAt(
    page: String,
    googleCode: String?,
): String {
    val opened = get(page)
    val google = Url(checkNotNull(opened.headers[HttpHeaders.Location]) { "No page to sign in on: ${opened.status}" })
    return checkNotNull(backFromGoogle(google, googleCode, opened.signInCookie()).headers[HttpHeaders.Location]) { "The server kept the browser" }
}

/** What the server answers a browser coming back from [google]'s page, with [cookie]. */
suspend fun HttpClient.backFromGoogle(
    google: Url,
    googleCode: String?,
    cookie: String?,
): HttpResponse {
    val callback = URLBuilder(checkNotNull(google.parameters["redirect_uri"])).apply {
        parameters.append("state", google.parameters["state"].orEmpty())
        if (googleCode != null) parameters.append("code", googleCode) else parameters.append("error", "access_denied")
    }
    return get(callback.buildString()) { if (cookie != null) header(HttpHeaders.Cookie, cookie) }
}

/** The "name=value" of the cookie that ties this browser to its sign-in. */
fun HttpResponse.signInCookie(): String? = headers.getAll(HttpHeaders.SetCookie)?.firstOrNull { it.startsWith("lb_sign_in=") }?.substringBefore(';')
