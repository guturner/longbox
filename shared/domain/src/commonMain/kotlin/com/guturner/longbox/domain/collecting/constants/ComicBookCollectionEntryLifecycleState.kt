package com.guturner.longbox.domain.collecting.constants

/** Full lifecycle of a physical comic book in the collection. */
enum class ComicBookCollectionEntryLifecycleState {
    PENDING,       // scanned, catalog lookup is queued or in progress
    LOOKUP_FAILED, // not found in catalog (after retries exhausted)
    IN_STACK,      // catalog resolved, organized in a named stack
    IN_BOX,        // catalog resolved, organized in a named box
    DELETED        // removed from collection
}