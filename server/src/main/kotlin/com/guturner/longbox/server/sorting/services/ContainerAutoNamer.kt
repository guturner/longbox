package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ContainerAutoName
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.server.collecting.services.ContainerContentsListener
import com.guturner.longbox.server.sorting.persistence.ContainerStore
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * Keeps a container left unnamed named after its first and last titles (FEAT-37): called whenever a comic goes in
 * or out, gets its title from the catalog, or the container is resorted. Containers with a typed name are left alone.
 */
class ContainerAutoNamer(
    private val store: ContainerStore,
    /** The account's arc aliases, for a container sorted by them (FEAT-46). */
    private val arcAliases: suspend (userId: UUID) -> StoryArcAliases = { StoryArcAliases.NONE },
    /** The account's comics; only the container's own are looked at. Last, so callers can pass it as a trailing lambda. */
    private val listEntries: suspend (userId: UUID) -> List<ComicBookCollectionEntry>,
) : ContainerContentsListener {
    private val log = LoggerFactory.getLogger(ContainerAutoNamer::class.java)

    /** [container]'s name from the titles inside, in its own order, or the placeholder while it has none. */
    suspend fun nameFor(
        userId: UUID,
        container: Container,
    ): String {
        val inside = listEntries(userId).filter { it.containerId == container.id }
        val aliases = if (container.entrySort.levels.any { it.field == ComicBookCollectionSortField.EVENT_ALIAS }) arcAliases(userId) else StoryArcAliases.NONE
        return ContainerAutoName.of(inside, container.entrySort, aliases) ?: ContainerAutoName.placeholder(container.kind)
    }

    /**
     * Names [container] again if it names itself and the titles inside call for a new name; returns it as it now
     * stands. Throws on a database failure, for callers whose own work is the rename.
     */
    suspend fun rename(
        userId: UUID,
        container: Container,
    ): Container {
        if (!container.isAutoNamed) return container
        val name = nameFor(userId, container)
        if (name == container.name) return container
        return store.rename(userId, UUID.fromString(container.id.value), name, autoNamed = true) ?: container
    }

    /**
     * After [containerId]'s comics changed: names it again if it names itself. Never fails the change that caused
     * it: the comic has already moved, so a failed rename is only logged and put right by the next one.
     */
    suspend fun refresh(
        userId: UUID,
        containerId: UUID?,
    ) {
        if (containerId == null) return
        try {
            store.find(userId, containerId)?.let { rename(userId, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Couldn't rename container {} from its titles", containerId, e)
        }
    }

    /** The container [userId]'s comic [entryId] is in, if any; looked up before it moves or goes, to rename after. */
    override suspend fun containerOf(
        userId: UUID,
        entryId: UUID,
    ): UUID? = ownerAndContainerOf(entryId)?.takeIf { (owner, _) -> owner == userId }?.second

    /** After the comic [entryId] changed (say, the catalog found its title): renames the container it's in, if any. */
    suspend fun refreshContainerOf(entryId: UUID) {
        val (userId, containerId) = ownerAndContainerOf(entryId) ?: return
        refresh(userId, containerId)
    }

    override suspend fun contentsChanged(
        userId: UUID,
        containerId: UUID?,
    ) = refresh(userId, containerId)

    override suspend fun entryChanged(entryId: UUID) = refreshContainerOf(entryId)

    private suspend fun ownerAndContainerOf(entryId: UUID): Pair<UUID, UUID>? = try {
        store.containerOf(entryId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("Couldn't find the container of entry {}", entryId, e)
        null
    }
}
