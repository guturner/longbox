package com.guturner.longbox.data.common.constants

object LocalStoreKeys {
    const val COMIC_BOOK_COLLECTION = "library-cache-v1"
    const val OUTBOX = "outbox-v1"
    const val COVER_SIZE = "cover-size-v1"
    const val CONTAINERS = "containers-cache-v3"

    /** The whole library's order as last fetched or chosen, for showing it away from home (FIX-99). */
    const val LIBRARY_SORT = "library-sort-cache-v1"
    const val THEME_MODE = "theme-mode-v1"

    /** How zoomed in the shelves are. Per device, since a phone and a wide monitor want different zooms. */
    const val SHELF_ZOOM = "shelf-zoom-v1"

    /** The per-device shelf layout from before layouts synced; read once to carry it over, then deleted. */
    const val LEGACY_SLOT_MAP = "slot-map-v1"
    const val PENDING_SHELF_LAYOUT = "shelf-layout-pending-v3"

    /** Present while saving the shelf layout, or sending the pull list's changes, is paused (FEAT-52). */
    const val SHELF_LAYOUT_PAUSED = "shelf-layout-paused-v1"
    const val PULL_LIST_PAUSED = "pull-list-paused-v1"

    /** Saved when shelves held 6 containers; widened to 12 per shelf once, then deleted (FEAT-50). */
    const val SIX_SLOT_CONTAINERS = "containers-cache-v2"
    const val SIX_SLOT_PENDING_SHELF_LAYOUT = "shelf-layout-pending-v2"

    /** Saved when shelves held 3 containers; widened once, then deleted (FEAT-34, and to 12 per shelf since FEAT-50). */
    const val LEGACY_CONTAINERS = "containers-cache-v1"
    const val LEGACY_PENDING_SHELF_LAYOUT = "shelf-layout-pending-v1"
    const val PULL_LIST = "pull-list-cache-v2"
    const val PENDING_PULL_LIST_CHANGES = "pull-list-pending-v1"

    /** The per-device pull list from before the pull list synced; sent up once, then deleted. */
    const val LEGACY_PULL_LIST = "pull-list-v1"
    const val LEGACY_PULL_LIST_PICK_UPS = "pull-list-checks-v1"
    const val LEGACY_PULL_LIST_SKIPS = "pull-list-skips-v1"

    /** The account's arcs list as last fetched, for showing it away from home (FEAT-33). */
    const val STORY_ARCS = "story-arcs-cache-v1"
}
