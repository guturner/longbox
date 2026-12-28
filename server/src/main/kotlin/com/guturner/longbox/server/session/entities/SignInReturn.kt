package com.guturner.longbox.server.session.entities

/**
 * Where the browser goes once someone has signed in: back to the app that sent it. Only the apps' own addresses are
 * taken, as anything else would hand a sign-in code to whoever wrote the link (an open redirect, RFC 9700 §4.11).
 */
@JvmInline
value class SignInReturn private constructor(val url: String) {
    companion object {
        /** The web app, on this server itself. */
        const val WEB = "web"

        /** The Android app's own link (RFC 8252 §7.1). */
        const val ANDROID = "longbox://signed-in"

        /** The desktop app, listening on this port of its own machine for the answer (RFC 8252 §7.3). */
        private val LOOPBACK = Regex("""http://127\.0\.0\.1:\d{1,5}/""")

        /** Null when [returnTo] isn't one of the apps'. */
        fun of(
            returnTo: String,
            serverUrl: String,
        ): SignInReturn? = when {
            returnTo == WEB -> SignInReturn("$serverUrl/")
            returnTo == ANDROID || LOOPBACK.matches(returnTo) -> SignInReturn(returnTo)
            else -> null
        }
    }
}
