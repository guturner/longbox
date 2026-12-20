package com.guturner.longbox.server.sorting.ports

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.entities.ShelfLayout
import com.guturner.longbox.server.collecting.ports.EntryContainerAssigner
import java.util.UUID

interface ContainerStore : EntryContainerAssigner {
    suspend fun list(userId: UUID): List<Container>
    suspend fun find(
        userId: UUID,
        containerId: UUID,
    ): Container?

    /** [autoNamed]: [name] was worked out from the titles inside, not typed (FEAT-37). */
    suspend fun insert(
        userId: UUID,
        containerId: UUID,
        name: String,
        kind: ContainerKind,
        autoNamed: Boolean = false,
    ): Container

    /** [autoNamed]: [newName] was worked out from the titles inside, not typed (FEAT-37). */
    suspend fun rename(
        userId: UUID,
        containerId: UUID,
        newName: String,
        autoNamed: Boolean = false,
    ): Container?
    suspend fun updateLabel(
        userId: UUID,
        containerId: UUID,
        label: ContainerLabel?,
    ): Container?

    /** Puts the given containers in shelf slots 1..n, in the order given (see [updateLayout]). */
    suspend fun reorder(
        userId: UUID,
        containerIds: List<UUID>,
    )

    /**
     * Saves the shelf layout ([slots]: index i is slot i, null is empty) as each container's
     * 1-based sort_order, placing any container it leaves out per [ShelfLayout.assign]. With
     * [onlyIfUnarranged], nothing changes unless the shelves are still in creation order.
     * Returns the user's containers as they now stand.
     */
    suspend fun updateLayout(
        userId: UUID,
        slots: List<UUID?>,
        onlyIfUnarranged: Boolean = false,
    ): List<Container>

    /** Saves how the container's comics are ordered (empty for the default order); null if it isn't the user's. */
    suspend fun updateEntrySort(
        userId: UUID,
        containerId: UUID,
        sort: ComicBookCollectionSortSpec,
    ): Container?

    /** The order the user's whole library shows in (FIX-99); empty until they've chosen one. */
    suspend fun librarySort(userId: UUID): ComicBookCollectionSortSpec

    /** Keeps the order the user chose for their whole library, in place of any before it; empty goes back to the default. */
    suspend fun saveLibrarySort(
        userId: UUID,
        sort: ComicBookCollectionSortSpec,
    )
    suspend fun delete(
        userId: UUID,
        containerId: UUID,
    ): Boolean
    suspend fun removeFromContainer(
        userId: UUID,
        entryId: UUID,
    ): ComicBookCollectionEntry?

    /** The owner and container of the comic [entryId], or null when it isn't in one (FEAT-37). */
    suspend fun containerOf(entryId: UUID): Pair<UUID, UUID>?

    /**
     * Puts a divider in the user's box at [position] (FEAT-47), the box's other dividers fitted around it. Refused
     * for a stack, and for a box with no room: a divider takes the room of one comic.
     */
    suspend fun insertDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
        position: Int,
    ): DividerChange

    /** Changes what a divider says and its colour. */
    suspend fun updateDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        draft: ComicBookDividerDraft,
    ): DividerChange

    /** Moves a divider to [position], the box's other dividers fitted around it. */
    suspend fun moveDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
        position: Int,
    ): DividerChange

    suspend fun deleteDivider(
        userId: UUID,
        containerId: UUID,
        dividerId: UUID,
    ): DividerChange

    /**
     * Fits the user's box's dividers to the comics in it after some left (FEAT-47): one now past the end moves to the
     * end, and keeps that place. Nothing happens for a container that isn't the user's.
     */
    suspend fun fitDividers(
        userId: UUID,
        containerId: UUID,
    )
}

/** What came of changing a box's dividers (FEAT-47). */
sealed interface DividerChange {
    /** Done: the box as it now stands. */
    data class Changed(val container: Container) : DividerChange

    /** The box, or the divider in it, isn't the user's. */
    data object NotFound : DividerChange

    /** Dividers only go in boxes. */
    data object NotABox : DividerChange

    /** No room for another divider. */
    data class Full(
        val containerName: String,
        val capacity: Int,
    ) : DividerChange
}
