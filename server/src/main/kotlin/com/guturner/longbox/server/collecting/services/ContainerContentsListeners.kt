package com.guturner.longbox.server.collecting.services

import java.util.UUID

/** Tells each of [listeners] in turn, so more than one feature can follow a container's comics (FEAT-47). */
class ContainerContentsListeners(private val listeners: List<ContainerContentsListener>) : ContainerContentsListener {

    /** The first answer any of them gives. */
    override suspend fun containerOf(
        userId: UUID,
        entryId: UUID,
    ): UUID? = listeners.firstNotNullOfOrNull { it.containerOf(userId, entryId) }

    override suspend fun contentsChanged(
        userId: UUID,
        containerId: UUID?,
    ) = listeners.forEach { it.contentsChanged(userId, containerId) }

    override suspend fun entryChanged(entryId: UUID) = listeners.forEach { it.entryChanged(entryId) }
}
