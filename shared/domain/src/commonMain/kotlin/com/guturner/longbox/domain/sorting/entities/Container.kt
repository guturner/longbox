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
) {
    /** How close to full it is, for the fill label's colour. */
    val fillLevel: ContainerFillLevel get() = ContainerFillLevel.of(entryCount, kind.capacity)
}
