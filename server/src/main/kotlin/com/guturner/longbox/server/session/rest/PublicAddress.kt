package com.guturner.longbox.server.session.rest

import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.header

/**
 * This server's address as the browser knows it, which is where Google has to send the browser back. Made from the
 * request, so one server can go by several names (at home, and on Tailscale). A made-up Host header gets nowhere:
 * Google only sends browsers back to the addresses listed with the client id.
 */
class PublicAddress(
    private val configured: String?,
    private val behindProxy: Boolean,
) {
    fun of(call: ApplicationCall): String {
        if (configured != null) return configured
        val forwarded = if (behindProxy) call.request.header(HttpHeaders.XForwardedHost)?.substringBefore(',')?.trim() else null
        val host = forwarded ?: call.request.header(HttpHeaders.Host) ?: "localhost"
        // Google takes http for this machine only, so anywhere else it's https, whatever the proxy says or doesn't.
        val scheme = if (host.substringBeforeLast(':', host) in THIS_MACHINE) "http" else "https"
        return "$scheme://$host"
    }

    private companion object {
        val THIS_MACHINE = setOf("localhost", "127.0.0.1")
    }
}
