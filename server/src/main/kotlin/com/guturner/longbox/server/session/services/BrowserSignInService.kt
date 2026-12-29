package com.guturner.longbox.server.session.services

import com.guturner.longbox.server.session.entities.AppUser
import com.guturner.longbox.server.session.entities.SignInReturn
import com.guturner.longbox.server.session.ports.GoogleSignInPage
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64

/** What to do with a browser that has come to sign in. */
sealed interface SignInStart {
    /** Send it to [googleUrl]. It must bring [state] back in a cookie, to show it's the browser that started. */
    data class Page(
        val googleUrl: String,
        val state: String,
    ) : SignInStart

    /** The server has no Google client of its own yet. */
    data object NotSetUp : SignInStart

    /** Not a link one of the apps would make. */
    data object BadRequest : SignInStart
}

/**
 * Signing in through the server (FIX-103), so an app needs to know nothing but the server's address, and each server
 * uses its owner's own Google client:
 *
 * 1. the app opens this server's sign-in page in the browser, with a PKCE challenge ([start]);
 * 2. Google sends the browser back here, and here it's checked who it is ([finish]);
 * 3. the browser goes back to the app with a one-time code, which is worth a session only together with the secret
 *    behind the challenge ([exchange]). So a code that leaks, or that another app catches, is worth nothing.
 *
 * What's under way is kept in memory: it lasts minutes, and a restart only means trying again.
 */
class BrowserSignInService(
    private val tokens: TokenService,
    private val google: GoogleSignInPage,
    private val now: () -> Instant = Instant::now,
) {
    private data class Started(
        val returnTo: SignInReturn,
        val appState: String,
        val appChallenge: String,
        val redirectUri: String,
        val googleVerifier: String,
    )

    private data class Checked(
        val user: AppUser,
        val appChallenge: String,
    )

    private val random = SecureRandom()
    private val started = ShortLived<Started>(START_TTL_SECONDS)
    private val checked = ShortLived<Checked>(CODE_TTL_SECONDS)

    val isReady: Boolean get() = google.isReady

    /** [appChallenge] and [appState] are the app's own; [serverUrl] is this server's address as the browser knows it. */
    fun start(
        appChallenge: String,
        appState: String,
        returnTo: String,
        serverUrl: String,
        callbackPath: String,
    ): SignInStart {
        if (!google.isReady) return SignInStart.NotSetUp
        val to = SignInReturn.of(returnTo, serverUrl)
        if (to == null || !CHALLENGE.matches(appChallenge) || !APP_STATE.matches(appState)) return SignInStart.BadRequest
        val state = secret()
        val verifier = secret()
        val redirectUri = serverUrl + callbackPath
        started.put(state, Started(to, appState, appChallenge, redirectUri, verifier), now())
        return SignInStart.Page(google.url(redirectUri, state, challengeOf(verifier)), state)
    }

    /**
     * The browser is back from Google with a [code], or with none when the user backed out. Returns where to send it: to
     * the app, with a code or an error. Null when nothing was started for it, or it was too long ago to say by whom.
     */
    suspend fun finish(
        state: String?,
        browserState: String?,
        code: String?,
    ): String? {
        // Only the browser that started this sign-in may finish it (RFC 6749 §10.12).
        if (state == null || state != browserState) return null
        val start = started.take(state, now()) ?: return null
        val idToken = code?.let { google.idTokenFor(it, start.redirectUri, start.googleVerifier) }
        val outcome = when {
            code == null -> "error=cancelled"

            idToken == null -> "error=failed"

            else -> when (val identity = tokens.identify(idToken)) {
                Identification.InvalidToken -> "error=failed"
                Identification.NotAllowed -> "error=not_allowed"
                is Identification.Known -> "code=" + secret().also { checked.put(it, Checked(identity.user, start.appChallenge), now()) }
            }
        }
        return "${start.returnTo.url}?$outcome&state=${start.appState}"
    }

    /** A session for whoever got [code], once: null unless [verifier] is what the sign-in's challenge was made from. */
    suspend fun exchange(
        code: String,
        verifier: String,
    ): IssuedTokens? {
        val signIn = checked.take(code, now()) ?: return null
        val isTheirs = MessageDigest.isEqual(challengeOf(verifier).toByteArray(), signIn.appChallenge.toByteArray())
        return if (isTheirs) tokens.startSession(signIn.user) else null
    }

    private fun secret(): String = base64Url(ByteArray(32).also(random::nextBytes))

    private fun challengeOf(verifier: String): String = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    private fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private companion object {
        /** Long enough to find a password and a second factor. */
        const val START_TTL_SECONDS = 10 * 60L
        const val CODE_TTL_SECONDS = 2 * 60L

        /** A SHA-256 hash in unpadded base64url. */
        val CHALLENGE = Regex("[A-Za-z0-9_-]{43}")
        val APP_STATE = Regex("[A-Za-z0-9_-]{16,128}")
    }
}
