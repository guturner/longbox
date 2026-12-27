package com.guturner.longbox.contract.common

const val API_V1 = "/api/v1"

/** Custom header every state-changing browser request must carry (CSRF defense, see docs/SECURITY.md). */
const val CSRF_HEADER = "X-Longbox-Client"

/**
 * Most `publisher` parameters one `GET /api/v1/releases` accepts; each is a Metron request on a cold
 * cache. Clients with more split the week into several calls.
 */
const val MAX_RELEASE_PUBLISHERS = 20

/** Names one request in the app's log and the server's, so the two can be matched up (#155). */
const val REQUEST_ID_HEADER = "X-Request-Id"
