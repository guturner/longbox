package com.guturner.longbox.domain.session.entities

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result

/** Where someone's Longbox server is: "https://nas.example.ts.net", with no path (FIX-103). */
data class ServerAddress private constructor(
    /** The name or IP address, without the port. */
    val host: String,
    val url: String,
) {
    companion object {
        /**
         * [typed] as people type or paste addresses: with or without "https://", in any case, with a page's path after
         * it. It has to be https, since sign-ins and session tokens travel over it, except on this very machine.
         */
        fun parse(typed: String): Result<ServerAddress> {
            val text = typed.trim()
            if (text.isEmpty()) return invalid("Type your server's address, like longbox.example.com.")
            val parts = ADDRESS.matchEntire(text) ?: return invalid("That doesn't look like an address. It should be like longbox.example.com.")
            val (typedScheme, typedHost, port) = parts.destructured
            val host = typedHost.lowercase()
            val isThisMachine = host in THIS_MACHINE
            val scheme = typedScheme.lowercase().ifEmpty { if (isThisMachine) "http" else "https" }
            if (scheme == "http" && !isThisMachine) return invalid("The address has to start with https://, so nobody on the way can read your sign-in.")
            return Result.Success(ServerAddress(host, "$scheme://$host$port"))
        }

        private fun invalid(message: String) = Result.Failure(ApplicationError.InvalidInput(message))

        private val ADDRESS = Regex("""(?:(https?)://)?([a-z0-9](?:[a-z0-9.-]*[a-z0-9])?)(:\d{1,5})?(?:[/?#]\S*)?""", RegexOption.IGNORE_CASE)
        private val THIS_MACHINE = setOf("localhost", "127.0.0.1")
    }
}
