package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSort
import com.guturner.longbox.domain.sorting.constants.ContainerKind

/**
 * Names a container left unnamed from the first and last titles in it, in the order it shows them (FEAT-37):
 * "Batman" … "Suicide Squad" is BATMA-SUISQ. Worked out again each time the container is resorted.
 */
object ContainerAutoName {
    /** Longest abbreviation of one title. */
    private const val MAX_LETTERS = 5

    /**
     * Left out when counting a title's words: the coordinating conjunctions, plus articles and "of", so
     * "Legion of Super Heroes" is LSH and "The Flash" is FLASH.
     */
    private val SKIPPED_WORDS = setOf("for", "and", "nor", "but", "or", "yet", "so", "a", "an", "the", "of")

    /**
     * The name for a container holding [entries], ordered as the container shows them: series then issue,
     * then [sort] on top, with the user's arc [aliases] (FEAT-46). Null when none of them has its comic yet, so
     * there's no title to go by.
     */
    fun of(
        entries: List<ComicBookCollectionEntry>,
        sort: ComicBookCollectionSortSpec = ComicBookCollectionSortSpec(),
        aliases: StoryArcAliases = StoryArcAliases.NONE,
    ): String? {
        val byDefault = entries.sortedWith(ComicBookCollectionSort.SERIES_THEN_ISSUE.comparator)
        val ordered = sort.comparator(aliases)?.let { byDefault.sortedWith(it) } ?: byDefault
        val titles = ordered.mapNotNull { entry -> entry.comicBook?.series?.name?.let(::abbreviate)?.takeIf { it.isNotEmpty() } }
        val first = titles.firstOrNull() ?: return null
        val last = titles.last()
        return if (first == last) first else "$first-$last"
    }

    /** What an unnamed container is called until it has a comic with a title. */
    fun placeholder(kind: ContainerKind): String = when (kind) {
        ContainerKind.STACK -> "New Stack"
        ContainerKind.SHORT_BOX -> "New Short Box"
        ContainerKind.LONG_BOX -> "New Long Box"
    }

    /**
     * One title's abbreviation, in capitals: the first five letters of a one-word title (BATMA), three of the first
     * word and two of the second for two words (SUISQ), and each word's initial, up to five, for more (LSH).
     * Hyphens and other punctuation join a word rather than split it, so Spider-Man is one word (SPIDE).
     */
    fun abbreviate(title: String): String {
        val words = title.split(Regex("\\s+"))
            .map { word -> word.filter(Char::isLetterOrDigit) }
            .filter { it.isNotEmpty() }
        // A title made only of skipped words ("And Then") still needs a name.
        val counted = words.filterNot { it.lowercase() in SKIPPED_WORDS }.ifEmpty { words }
        val letters = when (counted.size) {
            0 -> ""
            1 -> counted[0].take(MAX_LETTERS)
            2 -> counted[0].take(3) + counted[1].take(2)
            else -> counted.take(MAX_LETTERS).joinToString("") { it.take(1) }
        }
        return letters.uppercase()
    }
}
