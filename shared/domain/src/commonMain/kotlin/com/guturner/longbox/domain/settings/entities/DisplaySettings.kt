package com.guturner.longbox.domain.settings.entities

/**
 * How this device shows the app: the size of the covers, light or dark, and how far the shelves are zoomed in.
 * Each is the name of the app's choice, or null for its default. These stay on the device rather than syncing to
 * the account, by design: a phone and a wide monitor want different sizes and zooms, and a phone may be dark at
 * night while the desktop isn't. Everything else the user chooses syncs (see ARCHITECTURE.md).
 */
data class DisplaySettings(
    val coverSize: String? = null,
    val themeMode: String? = null,
    val shelfZoom: String? = null,
)
