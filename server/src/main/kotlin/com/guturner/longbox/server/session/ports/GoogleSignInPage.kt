package com.guturner.longbox.server.session.ports

/** Google's side of signing in with a browser: the page it shows, and what the page's answer is worth (FIX-103). */
interface GoogleSignInPage {
    /** False until the server has its own Google client id and secret, or once Google has refused them. */
    val isReady: Boolean

    /** Where to send the browser. Google sends it back to [redirectUri] with a code and [state]. */
    fun url(
        redirectUri: String,
        state: String,
        codeChallenge: String,
    ): String

    /** Trades the code Google sent back for the ID token of whoever signed in, or null if Google won't. */
    suspend fun idTokenFor(
        code: String,
        redirectUri: String,
        codeVerifier: String,
    ): String?
}
