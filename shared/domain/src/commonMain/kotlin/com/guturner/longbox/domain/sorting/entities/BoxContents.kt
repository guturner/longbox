package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookDividerId

/** One thing standing in a box: a comic, or a divider between comics (FEAT-47). */
sealed interface BoxItem {
    data class Comic(val entry: ComicBookCollectionEntry) : BoxItem

    data class Divider(val divider: ComicBookDivider) : BoxItem
}

/** Where a box's dividers stand among its comics (FEAT-47). */
object BoxContents {

    /**
     * The box front to back: [comics] in the order shown, with each of [dividers] at its position. A divider whose
     * position is past the end stands last.
     */
    fun of(
        comics: List<ComicBookCollectionEntry>,
        dividers: List<ComicBookDivider>,
    ): List<BoxItem> {
        val items: MutableList<BoxItem> = comics.mapTo(mutableListOf()) { BoxItem.Comic(it) }
        dividers.sortedBy { it.position }.forEach { divider ->
            items.add(divider.position.coerceIn(0, items.size), BoxItem.Divider(divider))
        }
        return items
    }

    /**
     * [dividers] with positions that fit a box of [comicCount] comics: each its own place, none past the end.
     * Dividers keep their positions where they can. [placed] has just been put where it is, so a divider already
     * there makes way for it by moving one place back, as do any behind that it would land on. A divider past the
     * end moves to the end (the user asked for that over keeping a place for it to go back to).
     */
    fun fit(
        dividers: List<ComicBookDivider>,
        comicCount: Int,
        placed: ComicBookDividerId? = null,
    ): List<ComicBookDivider> {
        if (dividers.isEmpty()) return dividers
        val ordered = dividers.sortedWith(compareBy<ComicBookDivider> { it.position.coerceAtLeast(0) }.thenBy { it.id != placed })
        val positions = IntArray(ordered.size)
        var previous = -1
        ordered.forEachIndexed { i, divider ->
            previous = maxOf(divider.position.coerceAtLeast(0), previous + 1)
            positions[i] = previous
        }
        // The last place in the box is comicCount + dividers - 1; any past it move back to the end, in order.
        var next = comicCount + ordered.size
        for (i in ordered.indices.reversed()) {
            next = minOf(positions[i], next - 1)
            positions[i] = next
        }
        return ordered.mapIndexed { i, divider -> divider.copy(position = positions[i]) }
    }
}
