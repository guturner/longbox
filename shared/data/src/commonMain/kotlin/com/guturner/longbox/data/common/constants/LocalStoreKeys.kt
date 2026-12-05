package com.guturner.longbox.data.common.constants

object LocalStoreKeys {
    const val COMIC_BOOK_COLLECTION = "library-cache-v1"
    const val OUTBOX = "outbox-v1"
    const val COVER_SIZE = "cover-size-v1"
    const val CONTAINERS = "containers-cache-v1"
    const val THEME_MODE = "theme-mode-v1"

    /** The per-device shelf layout from before layouts synced; read once to carry it over, then deleted. */
    const val LEGACY_SLOT_MAP = "slot-map-v1"
    const val PENDING_SHELF_LAYOUT = "shelf-layout-pending-v1"
}
