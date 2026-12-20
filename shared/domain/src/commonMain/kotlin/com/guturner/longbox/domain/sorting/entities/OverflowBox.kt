package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.sorting.constants.ContainerKind

/**
 * Where a scan goes when the box it was meant for filled up meanwhile, say with scans queued on another device
 * (FIX-72): a scan is never lost. Overflow boxes are long boxes named "Overflow", then "Overflow 2", "Overflow 3"...;
 * migration V13 made the first ones.
 */
object OverflowBox {
    const val NAME = "Overflow"
    val KIND = ContainerKind.LONG_BOX

    /** Whether [name] is one an overflow box is given. */
    fun isOverflowName(name: String): Boolean =
        name == NAME || (name.startsWith("$NAME ") && name.removePrefix("$NAME ").let { it.isNotEmpty() && it.all(Char::isDigit) })

    /** The name for a new overflow box: the first of "Overflow", "Overflow 2"... that no box in [taken] has. */
    fun nextName(taken: Set<String>): String = generateSequence(1) { it + 1 }.map { if (it == 1) NAME else "$NAME $it" }.first { it !in taken }
}
