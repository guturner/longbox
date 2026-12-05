package com.guturner.longbox.contract.common

const val API_V1 = "/api/v1"

/** Custom header every state-changing browser request must carry (CSRF defense, see docs/SECURITY.md). */
const val CSRF_HEADER = "X-Longbox-Client"

/**
 * Most `publisher` parameters one `GET /api/v1/releases` accepts; each is a Metron request on a cold
 * cache. Clients with more split the week into several calls.
 */
const val MAX_RELEASE_PUBLISHERS = 20
