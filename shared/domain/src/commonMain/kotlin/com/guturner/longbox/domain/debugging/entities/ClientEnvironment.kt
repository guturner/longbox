package com.guturner.longbox.domain.debugging.entities

/** The app a debug dump is from. */
data class ClientEnvironment(
    /** "Android", "Desktop" or "Web". */
    val platform: String = "Unknown",
    /** Null where the shell doesn't say. */
    val appVersion: String? = null,
    /** The operating system or browser, and the device. */
    val system: String? = null,
)
