package com.guturner.longbox.domain.sorting.constants

/** What a container is, and how many comics it holds when full ([capacity] is null for no limit). */
enum class ContainerKind(val capacity: Int?) {
    STACK(null),
    SHORT_BOX(150),
    LONG_BOX(300),
    ;

    /** How many comics it holds with [dividers] in it: each divider takes the room of one (FEAT-47). Null for no limit. */
    fun capacityWith(dividers: Int): Int? = capacity?.let { (it - dividers).coerceAtLeast(0) }

    /**
     * Whether [incoming] more comics, or dividers, fit beside the [occupied] comics and [dividers] dividers already in
     * it. The one rule for a full box (FIX-72), checked on the device before a scan or move and on the server as it saves.
     */
    fun hasRoomFor(
        incoming: Int,
        occupied: Int,
        dividers: Int,
    ): Boolean = capacityWith(dividers)?.let { occupied + incoming <= it } ?: true
}
