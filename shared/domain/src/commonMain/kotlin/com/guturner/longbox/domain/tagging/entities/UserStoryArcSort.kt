package com.guturner.longbox.domain.tagging.entities

import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField

/**
 * How the user's arcs list is ordered (FIX-98): one field, ascending or descending. It's the account's, saved on
 * the server, so every device shows the list the same way.
 */
data class UserStoryArcSort(
    val field: UserStoryArcSortField = UserStoryArcSortField.ALIAS,
    val ascending: Boolean = true,
) {
    /**
     * Arcs in this order. Case and punctuation don't matter, so ComicVine's quoted series names ("Batman" The Night
     * of the Owls) file under their words. Arcs that tie on [field] go by the other one, then by id, so the order
     * never shifts between loads; descending turns the whole order around.
     */
    val comparator: Comparator<UserStoryArc>
        get() {
            val byName = compareBy<UserStoryArc> { sortKey(it.name) }
            val byAlias = compareBy<UserStoryArc> { sortKey(it.displayName) }
            val order = when (this.field) {
                UserStoryArcSortField.NAME -> byName.then(byAlias)
                UserStoryArcSortField.ALIAS -> byAlias.then(byName)
            }.thenBy { it.id.value }
            return if (ascending) order else order.reversed()
        }

    companion object {
        /** By alias, A to Z: the order of the boxes. */
        val DEFAULT = UserStoryArcSort()

        /** [name] as it sorts: lower case, letters, digits and single spaces only ("Batman/Superman" sorts as "batmansuperman"). */
        internal fun sortKey(name: String): String =
            name.lowercase().filter { it.isLetterOrDigit() || it.isWhitespace() }.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
    }
}
