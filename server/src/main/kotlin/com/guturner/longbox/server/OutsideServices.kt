package com.guturner.longbox.server

import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineClient
import com.guturner.longbox.server.collecting.clients.metron.MetronClient
import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.marketplace.clients.ebay.EbayBrowseClient
import com.guturner.longbox.server.session.clients.google.GoogleOAuthClient
import com.guturner.longbox.server.session.entities.GoogleApiIdentityVerifier
import com.guturner.longbox.server.session.entities.GoogleIdentityVerifier
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import java.time.Instant

/**
 * Everything the server reaches outside itself: Google for sign-in, the HTTP clients of each integration and the
 * image proxy, and the time. Production uses the real ones. The server's route and end-to-end tests swap in local
 * stand-ins, so the whole server, composition root included, runs against a real database without touching the network.
 */
class OutsideServices(
    val googleIdentity: (AuthConfig) -> GoogleIdentityVerifier = { GoogleApiIdentityVerifier(it.googleClientIds) },
    val googleHttp: () -> HttpClient = GoogleOAuthClient::defaultHttpClient,
    val metronHttp: () -> HttpClient = MetronClient::defaultHttpClient,
    val comicVineHttp: () -> HttpClient = ComicVineClient::defaultHttpClient,
    val ebayHttp: () -> HttpClient = EbayBrowseClient::defaultHttpClient,
    val imageHttp: () -> HttpClient = ::defaultImageClient,
    /**
     * What time it is, for whatever expires, is retried later or is stamped with when it happened. The rate limiters
     * keep real time whatever this says: they pace real requests.
     */
    val clock: () -> Instant = Instant::now,
) {
    companion object {
        val REAL = OutsideServices()

        /** Cover images, fetched for the apps through the proxy. */
        fun defaultImageClient() = HttpClient(OkHttp) {
            followRedirects = false // a redirect could point the proxy at an internal host
            install(HttpTimeout) { requestTimeoutMillis = 15_000 }
        }
    }
}
