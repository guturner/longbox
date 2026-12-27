package com.guturner.longbox.presentation.debugging.constants

/** How saving a file to the device went. */
enum class FileSaveResult {
    SAVED,

    /** The user backed out of the save dialog. */
    CANCELLED,
    FAILED,
}
