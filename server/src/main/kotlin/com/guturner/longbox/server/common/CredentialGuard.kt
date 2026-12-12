package com.guturner.longbox.server.common

import org.slf4j.LoggerFactory
import java.util.concurrent.atomic.AtomicReference

/**
 * Once an outside service rejects our keys, or blocks us, nothing is sent to it again until the server restarts
 * (FEAT-42, generalized in FEAT-45). Repeating a request with bad credentials is how an IP gets blocklisted (it
 * happened with Metron), and a restart is needed to load fixed keys anyway.
 */
open class CredentialGuard(private val service: String) {
    private val log = LoggerFactory.getLogger(CredentialGuard::class.java)
    private val rejection = AtomicReference<String?>(null)

    /** Why the service is switched off, or null while it's usable. */
    val reason: String? get() = rejection.get()

    fun reject(why: String) {
        if (rejection.compareAndSet(null, why)) {
            log.error("{} rejected us ({}); no more {} requests until the server restarts", service, why, service)
        }
    }
}
