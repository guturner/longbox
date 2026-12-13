package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.server.collecting.services.ContainerContentsListener
import com.guturner.longbox.server.sorting.persistence.ContainerStore
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * Keeps a box's dividers within it as comics leave (FEAT-47): a divider left past the end moves to the end, and keeps
 * that place. Never fails the change that caused it: the comic has already gone, so a failure is only logged and
 * put right the next time comics leave.
 */
class DividerFitter(private val store: ContainerStore) : ContainerContentsListener {
    private val log = LoggerFactory.getLogger(DividerFitter::class.java)

    override suspend fun containerOf(
        userId: UUID,
        entryId: UUID,
    ): UUID? = try {
        store.containerOf(entryId)?.takeIf { (owner, _) -> owner == userId }?.second
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("Couldn't find the container of entry {}", entryId, e)
        null
    }

    override suspend fun contentsChanged(
        userId: UUID,
        containerId: UUID?,
    ) {
        if (containerId == null) return
        try {
            store.fitDividers(userId, containerId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Couldn't fit the dividers in container {}", containerId, e)
        }
    }

    /** A comic changing in place (say, the catalog found its title) doesn't move anything in the box. */
    override suspend fun entryChanged(entryId: UUID) = Unit
}
