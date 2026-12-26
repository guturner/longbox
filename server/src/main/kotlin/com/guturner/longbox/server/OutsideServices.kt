package com.guturner.longbox.server

import com.guturner.longbox.server.collecting.clients.comicvine.ComicVineClient
import com.guturner.longbox.server.collecting.clients.metron.MetronClient
import com.guturner.longbox.server.common.AuthConfig
import com.guturner.longbox.server.marketplace.clients.ebay.EbayBrowseClient
import com.guturner.longbox.server.session.entities.GoogleApiIdentityVerifier
import com.guturner.longbox.server.session.entities.GoogleIdentityVerifier
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout

/**
 * Everything the server reaches outside itself: Google for sign-in, and the HTTP clients of each integration and the
 * image proxy. Production uses the real ones. The end-to-end tests swap in local stand-ins, so the whole server,
 * composition root included, runs against a real database without touching the network.
 */
class OutsideServices(
    val googleIdentity: (AuthConfig) -> GoogleIdentityVerifier = { GoogleApiIdentityVerifier(it.googleClientIds) },
    val metronHttp: () -> HttpClient = MetronClient::defaultHttpClient,
    val comicVineHttp: () -> HttpClient = ComicVineClient::defaultHttpClient,
    val ebayHttp: () -> HttpClient = EbayBrowseClient::defaultHttpClient,
    val imageHttp: () -> HttpClient = ::defaultImageClient,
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
