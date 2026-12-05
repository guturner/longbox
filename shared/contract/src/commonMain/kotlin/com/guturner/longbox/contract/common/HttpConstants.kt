package com.guturner.longbox.contract.common

const val API_V1 = "/api/v1"

/** Custom header every state-changing browser request must carry (CSRF defense, see docs/SECURITY.md). */
const val CSRF_HEADER = "X-Longbox-Client"
