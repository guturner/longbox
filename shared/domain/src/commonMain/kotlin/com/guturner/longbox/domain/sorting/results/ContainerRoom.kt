package com.guturner.longbox.domain.sorting.results

import com.guturner.longbox.domain.sorting.entities.Container

/** Whether comics fit in a container before they're scanned or moved into it (FIX-72). */
sealed interface ContainerRoom {
    /** They all fit, or the container is a stack, which has no limit. */
    data object Fits : ContainerRoom

    /**
     * They don't all fit, so none should go in.
     * @param container the box, with [Container.entryCount] as it stands on this device
     * @param room how many more comics fit (0 when it's already full)
     * @param incoming how many comics were asked to go in
     */
    data class Full(
        val container: Container,
        val room: Int,
        val incoming: Int,
    ) : ContainerRoom
}
