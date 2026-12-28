package com.guturner.longbox.desktop

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Desktop
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI

/**
 * Signing in from a desktop app (RFC 8252): the page opens in the *system browser* (no embedded web view, §8.12), and
 * the browser is sent back to a loopback IP literal on an ephemeral port (§7.3), where this waits for it. What it brings
 * is checked by whoever asked: any page can call this address.
 */
internal class LoopbackSignIn(
    /** Opens the page in the system browser; tests play the browser instead. */
    private val openBrowser: (String) -> Unit = { Desktop.getDesktop().browse(URI(it)) },
    private val timeoutMillis: Long = 10 * 60_000L,
) {
    /** Opens the page [pageFor] makes, and returns the address the browser came back to; null if it never did. */
    suspend fun open(pageFor: suspend (returnTo: String) -> String?): String? = withContext(Dispatchers.IO) {
        val cameBackTo = CompletableDeferred<String>()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        val here = "http://127.0.0.1:${server.address.port}/"
        server.createContext("/") { exchange ->
            val query = exchange.requestURI.rawQuery
            // Browsers ask for a favicon too, which is no answer.
            val isAnswer = exchange.requestURI.path == "/" && query != null
            val body = if (isAnswer) "You can close this tab and return to Longbox.".toByteArray() else ByteArray(0)
            exchange.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
            exchange.sendResponseHeaders(if (isAnswer) 200 else 404, if (isAnswer) body.size.toLong() else -1)
            exchange.responseBody.use { it.write(body) }
            if (isAnswer) cameBackTo.complete("$here?$query")
        }
        server.start()
        try {
            val page = pageFor(here) ?: return@withContext null
            openBrowser(page)
            withTimeoutOrNull(timeoutMillis) { cameBackTo.await() }
        } finally {
            // A second, for the page to reach the browser.
            server.stop(if (cameBackTo.isCompleted) 1 else 0)
        }
    }
}
