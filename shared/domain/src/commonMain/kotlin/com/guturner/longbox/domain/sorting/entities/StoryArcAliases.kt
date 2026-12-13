package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.tagging.entities.UserStoryArc

/**
 * The aliases the user gave arcs on their list (FEAT-46), by the arc each stands for, so comics can be sorted and
 * searched by them. A saved catalog arc's alias goes with every comic the catalog puts in it.
 */
class StoryArcAliases(private val byKey: Map<StoryArcKey, String> = emptyMap()) {

    operator fun get(key: StoryArcKey): String? = byKey[key]

    /** The aliases of the arcs [entry] is in, by the catalog or by hand, in the order its arcs are listed. */
    fun aliasesOf(entry: ComicBookCollectionEntry): List<String> = entry.orderedStoryArcs().mapNotNull { (key, _) -> byKey[key] }.distinct()

    /**
     * The arc name [entry] sorts by under its aliases: the first of its arcs with an alias, else the first arc's own
     * name (the catalog's first, then the first attached by hand). Null when it's in no arc.
     */
    fun sortNameOf(entry: ComicBookCollectionEntry): String? {
        val arcs = entry.orderedStoryArcs()
        return arcs.firstNotNullOfOrNull { (key, _) -> byKey[key] } ?: arcs.firstOrNull()?.second
    }

    override fun equals(other: Any?): Boolean = other is StoryArcAliases && other.byKey == byKey

    override fun hashCode(): Int = byKey.hashCode()

    companion object {
        val NONE = StoryArcAliases()

        /** The aliases of the arcs on the user's list that have one. */
        fun of(arcs: List<UserStoryArc>): StoryArcAliases = StoryArcAliases(arcs.mapNotNull { arc -> arc.alias?.let { StoryArcKey.of(arc) to it } }.toMap())
    }
}

/** The arcs [this] comic is in with each one's own name: the catalog's, in its order, then those attached by hand. */
private fun ComicBookCollectionEntry.orderedStoryArcs(): List<Pair<StoryArcKey, String>> =
    comicBook?.storyArcs.orEmpty().map { StoryArcKey.Catalog(it.id) to it.name } + userStoryArcs.map { StoryArcKey.of(it) to it.name }
