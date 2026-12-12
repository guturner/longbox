package com.guturner.longbox.server.marketplace.clients.ebay

import com.guturner.longbox.server.common.CredentialGuard

/**
 * Once eBay rejects our keys, nothing is sent to eBay again until the server restarts (FEAT-42). Repeating a
 * request with bad credentials is how an IP gets blocklisted (it happened with Metron).
 */
class EbayCredentialGuard : CredentialGuard("eBay")
