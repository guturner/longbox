package com.guturner.longbox.domain.marketplace.entities

import com.guturner.longbox.domain.collecting.entities.ComicBook

/** Raw copies, or professionally graded ("slabbed") ones. */
enum class SlabPreference { RAW, SLABBED }

/**
 * What a price check looks for (FEAT-42): the comic, plus the details that move its price. [printing] is
 * 1 for a first printing; the UPC add-on usually says which printing a copy is. [cover] is "Cover B" through
 * "Cover H" or a variant's own name ("1:25 Ratio"), and null for Cover A. A null [grade] means any grade.
 */
data class PriceCheck(
    val seriesName: String,
    val issueNumber: String,
    val printing: Int? = null,
    val cover: String? = null,
    val grade: ComicBookGrade? = null,
    val slab: SlabPreference = SlabPreference.RAW,
) {
    /**
     * Keywords a marketplace can search on. The UPC stays out: sellers rarely type it, and every keyword
     * must match. Printing, grade and a lettered cover are checked against each listing's title instead of
     * searched for, since sellers write a cover as "CVR B", "Cover B" or "#5B". A variant's own name is searched.
     */
    val search: MarketplaceSearch
        get() = MarketplaceSearch.of(seriesName, issueNumber, cover?.takeIf { it.isNotBlank() && coverLetter == null })

    /** "A" for the regular cover, "B" to "H" for those covers, and null for a variant known only by name. */
    val coverLetter: String?
        get() = if (cover == null) COVER_LETTERS.first() else COVER_LETTERS.firstOrNull { letteredCover(it) == cover }

    companion object {
        /** Covers A through H, which barcodes number 1 through 8. */
        val COVER_LETTERS: List<String> = listOf("A", "B", "C", "D", "E", "F", "G", "H")

        /** The [cover] value for a lettered cover: null for A, the regular cover; "Cover B" and so on otherwise. */
        fun letteredCover(letter: String): String? = if (letter == COVER_LETTERS.first()) null else "Cover $letter"

        fun forComicBook(
            comicBook: ComicBook,
            printing: Int? = null,
            cover: String? = null,
        ): PriceCheck = PriceCheck(comicBook.series.name, comicBook.issueNumber.raw, printing, cover)
    }
}
