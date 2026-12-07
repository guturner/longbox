package com.guturner.longbox.domain.sorting.constants

/** How close a box is to full, so every client can warn before it fills (FIX-72). */
enum class ContainerFillLevel {
    /** Plenty of room, or a stack, which has no limit. */
    ROOMY,

    /** At least [FILLING_UP_PERCENT] full. */
    FILLING_UP,

    /** At least [NEARLY_FULL_PERCENT] full, including full and overfilled boxes. */
    NEARLY_FULL,
    ;

    companion object {
        const val FILLING_UP_PERCENT = 80
        const val NEARLY_FULL_PERCENT = 95

        /**
         * The level for [entryCount] comics in a container of [capacity] (null for no limit). Uses the
         * same whole-number percent the clients show, so a label reading "95%" is always NEARLY_FULL.
         */
        fun of(
            entryCount: Int,
            capacity: Int?,
        ): ContainerFillLevel {
            if (capacity == null || capacity <= 0) return ROOMY
            val percent = entryCount * 100 / capacity
            return when {
                percent >= NEARLY_FULL_PERCENT -> NEARLY_FULL
                percent >= FILLING_UP_PERCENT -> FILLING_UP
                else -> ROOMY
            }
        }
    }
}
