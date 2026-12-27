package com.guturner.longbox.domain.logging.entities

import com.guturner.longbox.domain.logging.constants.ApiCallAuth

/**
 * One request to the Longbox server and what came back, kept with the log entry about it (#155). Tokens, cookies and
 * email addresses are taken out before it's made, so it can be shown, copied and shared.
 */
data class LoggedApiCall(
    /** Sent as `X-Request-Id`, and in the server's own log lines for the request. */
    val requestId: String,
    val method: String,
    val url: String,
    val durationMillis: Long,
    val requestHeaders: Map<String, String> = emptyMap(),
    val requestBody: LoggedBody? = null,
    val auth: ApiCallAuth = ApiCallAuth.NONE,
    /** Null when no answer came. */
    val status: Int? = null,
    val responseHeaders: Map<String, String> = emptyMap(),
    val responseBody: LoggedBody? = null,
) {
    /**
     * The same request for a terminal (bash, zsh, Git Bash). The session is a variable to set first, so a copied
     * command never carries one.
     */
    fun toCurl(): String = buildList {
        add("curl -i" + if (method == "GET") "" else " -X $method")
        requestHeaders.forEach { (name, value) -> add("-H ${quoted("$name: $value")}") }
        when (auth) {
            ApiCallAuth.NONE -> Unit
            ApiCallAuth.BEARER -> add("-H \"Authorization: Bearer \$LONGBOX_TOKEN\"")
            ApiCallAuth.COOKIE -> add("-b \"\$LONGBOX_COOKIE\"")
        }
        // Half a body would only be refused, so a cut one is left for the user to fill in.
        requestBody?.let { add("--data-raw ${if (it.isTruncated) "\"\$(cat request-body.json)\"" else quoted(it.text)}") }
        add(quoted(url))
    }.joinToString(" \\\n  ")

    private fun quoted(text: String): String = "'" + text.replace("'", "'\\''") + "'"
}

/** A request's or answer's body, cut short when it's long. */
data class LoggedBody(
    val text: String,
    val isTruncated: Boolean = false,
)
