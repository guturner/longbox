package com.guturner.longbox.domain.sorting.entities

/**
 * Where containers sit on the shelves, shared by the server (which stores it per account) and the
 * clients (which draw it as a grid).
 *
 * A layout is a list of slots read left to right, row by row, [SLOTS_PER_SHELF] to a shelf: index
 * `i` is slot `i`, null is an empty slot. On a [Container] the slot is stored as
 * [Container.sortOrder], which is 1-based (slot index + 1); a gap between sort orders is an empty slot.
 */
object ShelfLayout {

    /** How many containers fit on one shelf (FEAT-50). */
    const val SLOTS_PER_SHELF = 12

    /** How many fit from FEAT-34 until FEAT-50. Layouts saved then are [widened] to [SLOTS_PER_SHELF]. */
    const val SIX_SLOTS_PER_SHELF = 6

    /** How many fit before FEAT-34. Layouts saved then are [widened] to [SLOTS_PER_SHELF] too. */
    const val LEGACY_SLOTS_PER_SHELF = 3

    /**
     * The 1-based slot that [slot], saved when shelves held [from], is on shelves of [to]: the same
     * shelf, the same place on it. 0 or less ("not placed yet") stays as it is. Widening in steps
     * (3 to 6, then 6 to 12) lands where widening straight from 3 to 12 does.
     */
    fun widenedSlot(
        slot: Int,
        from: Int,
        to: Int = SLOTS_PER_SHELF,
    ): Int {
        require(from in 1..to) { "Shelves only ever get wider: $from to $to" }
        if (slot <= 0) return slot
        val index = slot - 1
        return index / from * to + index % from + 1
    }

    /** [layout], saved when shelves held [from], on shelves of [to], with every container on the same shelf as before. */
    fun <T> widened(
        layout: List<T?>,
        from: Int,
        to: Int = SLOTS_PER_SHELF,
    ): List<T?> {
        val wide = MutableList<T?>(widenedSlot(layout.size, from, to).coerceAtLeast(0)) { null }
        layout.forEachIndexed { index, id -> wide[widenedSlot(index + 1, from, to) - 1] = id }
        return wide
    }

    /** [layout] split into shelves of [SLOTS_PER_SHELF], the last one padded with empty slots. */
    fun <T> shelves(layout: List<T?>): List<List<T?>> = layout.chunked(SLOTS_PER_SHELF) { shelf -> shelf + List(SLOTS_PER_SHELF - shelf.size) { null } }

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
