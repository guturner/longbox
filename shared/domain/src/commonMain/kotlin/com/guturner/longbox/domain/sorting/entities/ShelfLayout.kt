package com.guturner.longbox.domain.sorting.entities

/**
 * Where containers sit on the shelves, shared by the server (which stores it per account) and the
 * clients (which draw it as a grid).
 *
 * A layout is a list of slots read left to right, row by row: index `i` is slot `i`, null is an
 * empty slot. On a [Container] the slot is stored as [Container.sortOrder], which is 1-based
 * (slot index + 1); a gap between sort orders is an empty slot.
 */
object ShelfLayout {

    /**
     * Works out every container's new 1-based slot when [requested] is saved.
     *
     * @param current every container that exists, paired with its current 1-based slot (0 or less
     *   for "not placed yet"), in the order that should win when two claim the same slot.
     * @param requested the desired layout. Ids not in [current] (deleted on another device) are
     *   treated as empty slots, and only the first slot an id appears in counts.
     * @return a slot for every id in [current]. Containers missing from [requested] (created on
     *   another device since this layout was read) keep their slot if it's still free, otherwise
     *   they take the first free slot — the same place a newly created container goes.
     */
    fun <T> assign(
        current: List<Pair<T, Int>>,
        requested: List<T?>,
    ): Map<T, Int> {
        val known = current.mapTo(HashSet()) { it.first }
        val slots = LinkedHashMap<T, Int>()
        val taken = HashSet<Int>()

        requested.forEachIndexed { index, id ->
            if (id != null && id in known && id !in slots) {
                slots[id] = index + 1
                taken += index + 1
            }
        }

        val unplaced = mutableListOf<T>()
        current.filter { (id, _) -> id !in slots }.forEach { (id, slot) ->
            if (slot > 0 && slot !in taken) {
                slots[id] = slot
                taken += slot
            } else {
                unplaced += id
            }
        }

        var next = 1
        unplaced.forEach { id ->
            while (next in taken) next++
            slots[id] = next
            taken += next
        }
        return slots
    }

    /**
     * Expands 1-based slots into a layout. Containers without a slot (0 or less), or whose slot an
     * earlier one in [placed] already holds, are left out; callers append them wherever suits.
     */
    fun <T> grid(placed: List<Pair<T, Int>>): List<T?> {
        val size = placed.maxOfOrNull { it.second }?.coerceAtLeast(0) ?: 0
        val grid = MutableList<T?>(size) { null }
        placed.forEach { (id, slot) ->
            if (slot > 0 && grid[slot - 1] == null) grid[slot - 1] = id
        }
        return grid
    }

    /**
     * True when [current] (in creation order) still has the shelves in creation order, i.e. nobody
     * has arranged them since. Gaps left by deleted containers don't count as arranging.
     */
    fun <T> isInCreationOrder(current: List<Pair<T, Int>>): Boolean = current.zipWithNext().all { (a, b) -> a.second < b.second }
}
