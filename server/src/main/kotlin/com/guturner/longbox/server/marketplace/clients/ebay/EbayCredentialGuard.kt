package com.guturner.longbox.server.marketplace.clients.ebay

import org.slf4j.LoggerFactory
import java.util.concurrent.atomic.AtomicReference

/**
 * Once eBay rejects our keys, nothing is sent to eBay again until the server restarts (FEAT-42).
 * Repeating a request with bad credentials is how an IP gets blocklisted (it happened with Metron), and a
 * restart is needed to load fixed keys anyway.
 */
class EbayCredentialGuard {
    private val log = LoggerFactory.getLogger(EbayCredentialGuard::class.java)
    private val rejection = AtomicReference<String?>(null)

    /** Why eBay is switched off, or null while it's usable. */
    val reason: String? get() = rejection.get()

    fun reject(why: String) {
        if (rejection.compareAndSet(null, why)) {
            log.error("eBay rejected our credentials ({}); no more eBay requests until the server restarts", why)
        }
    }
}
