package com.guturner.longbox.desktop

import java.io.File
import java.util.Properties

/** What the server URL is until one is set: Settings opens on its own while it's this. */
internal const val DEFAULT_SERVER_URL = "https://longbox.local"

/**
 * Public identifiers only (server URL, OAuth client id/secret).
 * Stored in %APPDATA%\Longbox\longbox.properties — survives MSI reinstalls.
 */
internal data class DesktopConfig(
    val serverUrl: String,
    val googleClientId: String,
    val googleClientSecret: String,
) {
    companion object {
        fun load(dir: File): DesktopConfig {
            val props = Properties()
            File(dir, "longbox.properties").takeIf { it.exists() }?.inputStream()?.use(props::load)
            return DesktopConfig(
                serverUrl = props.getProperty("serverUrl", DEFAULT_SERVER_URL),
                googleClientId = props.getProperty("googleDesktopClientId", ""),
                googleClientSecret = props.getProperty("googleDesktopClientSecret", ""),
            )
        }
    }

    fun save(dir: File) {
        val file = File(dir, "longbox.properties")
        // Preserve any keys we don't know about.
        val props = Properties()
        if (file.exists()) file.inputStream().use { props.load(it) }
        props.setProperty("serverUrl", serverUrl)
        props.setProperty("googleDesktopClientId", googleClientId)
        props.setProperty("googleDesktopClientSecret", googleClientSecret)
        file.outputStream().use { props.store(it, "Longbox desktop configuration") }
    }
}
