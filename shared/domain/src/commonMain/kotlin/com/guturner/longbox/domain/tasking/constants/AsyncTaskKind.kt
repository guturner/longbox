package com.guturner.longbox.domain.tasking.constants

/** What an asynchronous task does (FEAT-52). */
enum class AsyncTaskKind {
    /** A scan saved on this device, on its way to the server. */
    ADD_SCAN,

    /** A comic removed on this device, on its way to the server. */
    REMOVE_COMIC,

    /** The server finding a scan's comic in the catalog. */
    LOOK_UP_COMIC,

    /** Sending what's queued here, then fetching the library. */
    SYNC_LIBRARY,

    /** Sending the pull list's changes. */
    SYNC_PULL_LIST,

    /** Saving where the containers stand on the shelves. */
    SAVE_SHELF_LAYOUT,

    /** Filing comics in a container, one by one. */
    MOVE_COMICS,
}
