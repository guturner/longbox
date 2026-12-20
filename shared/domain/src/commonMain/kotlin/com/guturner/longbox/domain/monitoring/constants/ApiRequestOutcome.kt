package com.guturner.longbox.domain.monitoring.constants

/** What became of one request Longbox meant to send to an outside API (FEAT-40). */
enum class ApiRequestOutcome(val label: String) {
    /** Sent and answered (a "not found" is an answer too). */
    SUCCEEDED("Succeeded"),

    /** Sent, and the provider said to slow down. */
    RATE_LIMITED("Rate limited"),

    /** Sent, or tried, and it failed some other way: unreachable, an error page. */
    FAILED("Failed"),

    /** Never sent: Longbox held it back at a limit's block threshold, so the provider never saw it. */
    HELD_BACK("Held back"),
    ;

    /** Whether the provider saw it, and so whether it counts against the provider's limits. */
    val wasSent: Boolean get() = this != HELD_BACK
}
