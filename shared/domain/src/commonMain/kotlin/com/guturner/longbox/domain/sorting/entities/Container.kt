package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerFillLevel
import com.guturner.longbox.domain.sorting.constants.ContainerKind

data class Container(
    val id: ContainerId,
    val name: String,
    val kind: ContainerKind,
    val entryCount: Int,
    val createdAtEpochMillis: Long,
    val label: ContainerLabel? = null,
    /** 1-based shelf slot, shared by every device on the account (see [ShelfLayout]); 0 = not placed yet. */
    val sortOrder: Int = 0,
    /** How the comics in this container are ordered, shared by every device on the account; empty for the default order. */
    val entrySort: ComicBookCollectionSortSpec = ComicBookCollectionSortSpec(),
    /** Left unnamed, so [name] comes from the titles inside and is worked out again on each resort (FEAT-37). */
    val isAutoNamed: Boolean = false,
    /** The dividers between its comics, front to back (FEAT-47); only boxes have them. */
    val dividers: List<ComicBookDivider> = emptyList(),
    /** When this device got [entryCount] from the server (FIX-102); null where that isn't known. */
    val countedAtEpochMillis: Long? = null,
) {
    /** How many comics it holds when full: each divider takes the room of one (FEAT-47). Null for no limit. */
    val capacity: Int? get() = kind.capacityWith(dividers.size)

    /** Whether [incoming] more comics fit beside [occupied] (by default, the ones it holds); see [ContainerKind.hasRoomFor]. */
    fun hasRoomFor(
        incoming: Int,
        occupied: Int = entryCount,
    ): Boolean = kind.hasRoomFor(incoming, occupied, dividers.size)

    /**
     * Whether the device's copy of the library has yet to catch up with this container (FIX-102): the server counted
     * its comics after the library last synced, at [librarySyncedAtEpochMillis] (null for never), and the count isn't
     * the [syncedComics] the device has in it. Once the library syncs again, the device's comics are the truth.
     */
    fun isAheadOfLibrary(
        syncedComics: Int,
        librarySyncedAtEpochMillis: Long?,
    ): Boolean {
        val countedAt = countedAtEpochMillis ?: return false
        return syncedComics != entryCount && (librarySyncedAtEpochMillis == null || librarySyncedAtEpochMillis < countedAt)
    }

    companion object {
        const val MAX_NAME_LENGTH = 100

        /** Why [name] can't be a container's name, as a message for the user; null if it can. Blank names it from its titles (FEAT-37). */
        fun nameProblem(name: String): String? = "Names can be up to $MAX_NAME_LENGTH characters.".takeIf { name.trim().length > MAX_NAME_LENGTH }
    }

    /** How close to full it is, for the fill label's colour; a box its dividers leave no room in is full. */
    val fillLevel: ContainerFillLevel
        get() = if (capacity == 0) ContainerFillLevel.NEARLY_FULL else ContainerFillLevel.of(entryCount, capacity)
}
