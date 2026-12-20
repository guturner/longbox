package com.guturner.longbox.domain.monitoring.constants

/** How close a limit is to running out (FEAT-40), against its warn and block thresholds. */
enum class ApiUsageLevel {
    OK,

    /** At or past the warn threshold. */
    WARN,

    /** At or past the block threshold: Longbox holds further requests back until the window frees up. */
    BLOCK,
}
