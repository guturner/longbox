package com.guturner.longbox.domain.collecting.constants

/** What can be done to a scan's catalog lookup on the server (FEAT-52). */
enum class CatalogLookupAction {
    /** Holds it until [RESUME]. */
    PAUSE,
    RESUME,

    /** Gives up on it: the scan stays in the collection as not found, to link by hand or scan again. */
    STOP,
}
