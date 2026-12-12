package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.domain.common.ApplicationError

/**
 * What the app shows when eBay can't answer (FEAT-42). They're InvalidInput, with messages written for the
 * user, rather than Unauthorized (which the app reads as "sign in again") or Offline (which it explains as
 * "Is Tailscale connected?"); the home server is reachable, it's eBay that isn't.
 */
object EbayErrors {
    fun credentialsRejected() = ApplicationError.InvalidInput(
        "eBay rejected the server's keys. Check EBAY_CLIENT_ID, EBAY_CLIENT_SECRET and that the keyset is enabled, then restart the server.",
    )

    fun unreachable() = ApplicationError.InvalidInput("eBay isn't answering right now. Try again in a few minutes.")

    fun rateLimited(retryAfterSeconds: Long) =
        ApplicationError.InvalidInput("eBay asked us to slow down. Try again in about ${(retryAfterSeconds + 59) / 60} min.")

    fun dailyLimitReached() = ApplicationError.InvalidInput("Today's eBay searches are used up. Try again tomorrow.")
}
