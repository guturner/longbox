package com.guturner.longbox.domain.monitoring.constants

/** Where a limit's current usage comes from (FEAT-40). */
enum class ApiUsageSource(val label: String) {
    /** The provider's own count, from its rate limit headers or usage API. */
    REPORTED("Reported by the provider"),

    /** Longbox's count of what it sent in the limit's window, for a provider that doesn't say. */
    ESTIMATED("Estimated by Longbox"),
}
