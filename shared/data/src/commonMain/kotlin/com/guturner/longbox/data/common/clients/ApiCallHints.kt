package com.guturner.longbox.data.common.clients

/** What a failed request to the server usually means, to log beside it (#155). Null when there's nothing useful to add. */
internal object ApiCallHints {
    /** [code] is the server's own name for the error, when it's the Longbox server that answered. */
    fun forStatus(
        status: Int,
        code: String?,
    ): String? = when (status) {
        // An ended session is refused without a body; the server passes on a catalog's refusal with this code.
        401 -> if (code == "unauthorized") {
            "A catalog behind the server (Metron or ComicVine) rejected the server's credentials"
        } else {
            "Not signed in, or the session has ended"
        }

        403 -> if (code == "csrf") {
            "The request lacked the header that shows it's from Longbox"
        } else {
            "The Google account may not be in the server's ALLOWED_GOOGLE_EMAILS"
        }

        404 -> if (code == null) "The server doesn't know this address: it may be older than the app, or not Longbox" else null

        429 -> "Too many requests: Longbox's own limit, or a catalog's behind it (see the API Monitor)"

        500 -> "A fault in the server: look for the request id in its log"

        502, 504 -> if (code == null) {
            "Something in front of the server answered for it: the server may be down"
        } else {
            "The server is up, but a catalog or marketplace behind it failed (see the API Monitor)"
        }

        503 -> "The server is up, but can't reach its database, or it's starting"

        else -> null
    }

    /** Goes by the exception's names and message, the only thing every platform's HTTP engine has in common. */
    fun forException(description: String): String? = when {
        description.hasAny("UnresolvedAddress", "UnknownHost", "resolve host") -> "The server's address wasn't found: check it, DNS and the VPN"
        description.hasAny("Timeout", "timed out") -> "No answer in time: the server is off, busy, or on a network this device isn't on"
        description.hasAny("SSL", "Certificate", "CertPath") -> "The server's certificate isn't trusted here, or it doesn't speak HTTPS"
        description.hasAny("CLEARTEXT") -> "Android blocks plain http to this address: use https"
        description.hasAny("refused") -> "Nothing is listening there: the server is down, or the port is wrong"
        description.hasAny("No route", "unreachable", "Fail to fetch", "Failed to fetch") -> "This device can't get to the server from this network"
        else -> null
    }

    private fun String.hasAny(vararg words: String) = words.any { contains(it, ignoreCase = true) }
}
