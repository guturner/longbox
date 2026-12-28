package com.guturner.longbox.desktop

import java.io.File
import java.util.Properties

/** What the server URL was until one was set, before FIX-103. */
private const val PLACEHOLDER = "https://longbox.local"

/**
 * The server from `%APPDATA%\Longbox\longbox.properties`, where versions before FIX-103 kept it, or null. It's only used
 * until a server is chosen in the app, which remembers it from then on.
 */
internal fun serverFromProperties(dir: File): String? {
    val file = File(dir, "longbox.properties").takeIf { it.exists() } ?: return null
    val url = Properties().apply { file.inputStream().use(::load) }.getProperty("serverUrl")?.trim()
    return url?.takeIf { it.isNotEmpty() && it != PLACEHOLDER }
}
