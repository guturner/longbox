package com.guturner.longbox.domain.marketplace.entities

import com.guturner.longbox.domain.collecting.entities.ComicBook

/** What to look for on a marketplace (FEAT-42): free-text keywords, the way a buyer would type them. */
data class MarketplaceSearch(val keywords: String) {
    companion object {
        /**
         * "<title> <issue number>", e.g. "Batman 150". No UPC: sellers rarely type one, and a marketplace keyword
         * search needs every word to match.
         */
        fun forComicBook(comicBook: ComicBook): MarketplaceSearch = of(comicBook.series.name, comicBook.issueNumber.raw)

        /** Keywords from [parts], tidied (see [dropPunctuation]); null parts are left out. */
        fun of(vararg parts: String?): MarketplaceSearch = MarketplaceSearch(dropPunctuation(parts.filterNotNull().joinToString(" ")))

        /**
         * Drops punctuation that a comic title has but sellers don't usually type: "Batman & Robin: Year One – Dynamic
         * Duos 5" becomes "Batman Robin Year One Dynamic Duos 5".
         */
        fun dropPunctuation(text: String): String = text.replace(PUNCTUATION, " ")
            .split(' ')
            .filter { word -> word.any { it.isLetterOrDigit() } }
            .joinToString(" ")

        private val PUNCTUATION = Regex("""[^\p{L}\p{N}'./-]+""")
    }
}
