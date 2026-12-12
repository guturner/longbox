package com.guturner.longbox.domain.marketplace.entities

/**
 * Narrows a marketplace's keyword matches to the copies a price check describes (FEAT-42). Marketplace
 * search is loose ("Batman 1" turns up Batman #10 and lots of ten), so each listing's title is checked here.
 */
object ListingFilters {

    private val GRADING_COMPANIES = Regex("""\b(CGC|CBCS|PGX|graded|slab(bed)?)\b""", RegexOption.IGNORE_CASE)
    private val LOT = Regex("""\b(lot|set|run|bundle|collection)\b""", RegexOption.IGNORE_CASE)

    /** "2nd print", "second printing", "3rd ptg" and the like: any printing after the first. */
    private val LATER_PRINTING = Regex(
        """\b(([2-9]|1[0-9])(nd|rd|th)|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)\s+(print|printing|ptg)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** A grade written in the title: "CGC 9.8", "9.4 NM", "VF 8.0". */
    private val NUMERIC_GRADE = Regex("""(?<![\d.#])(10\.0|[0-9]\.[0-9])(?![\d.])""")

    fun isSlabbed(title: String): Boolean = GRADING_COMPANIES.containsMatchIn(title)

    /** The numeric grade in a title, when it has one that's on the 0.5-10.0 scale. */
    fun gradeInTitle(title: String): Double? = NUMERIC_GRADE.findAll(title)
        .mapNotNull { it.value.toDoubleOrNull() }
        .firstOrNull { ComicBookGrade.forNumeric(it) != null }

    /** The printing a title names (2 for "2nd Printing"), 1 when it names none. */
    fun printingInTitle(title: String): Int {
        val match = LATER_PRINTING.find(title) ?: return 1
        val word = match.groupValues[1].lowercase()
        return word.takeWhile { it.isDigit() }.toIntOrNull() ?: ORDINALS.indexOf(word).let { if (it < 0) 1 else it + 2 }
    }

    /** Keeps listings for this one issue, in the wanted printing and slab preference; drops lots. */
    fun matching(
        listings: List<MarketplaceListing>,
        priceCheck: PriceCheck,
    ): List<MarketplaceListing> = listings.filter { listing ->
        val title = listing.title
        val wantedPrinting = priceCheck.printing ?: 1
        !LOT.containsMatchIn(title) &&
            mentionsIssue(title, priceCheck.issueNumber) &&
            printingInTitle(title) == wantedPrinting &&
            when (priceCheck.slab) {
                SlabPreference.RAW -> !isSlabbed(title)
                SlabPreference.SLABBED -> isSlabbed(title)
            }
    }

    /** True when [title] names issue [issueNumber] as a whole number, so "Batman 1" isn't "Batman 10" or "#100". */
    fun mentionsIssue(
        title: String,
        issueNumber: String,
    ): Boolean {
        val number = Regex.escape(issueNumber.trim())
        return Regex("""(?<![\d.])#?\s?$number(?![\d]|\.\d)""").containsMatchIn(title)
    }

    /**
     * Which of a marketplace's grade values ("9.8 Near Mint/Mint", "Very Fine Grade 8.5", "Ungraded") fall in
     * [grade]'s band, judged by the number in each. Values with characters that would break a filter are skipped.
     */
    fun gradeAspectValues(
        grade: ComicBookGrade,
        values: List<String>,
    ): List<String> = values.filter { value ->
        value.none { it in FILTER_SYNTAX } &&
            NUMERIC_GRADE.find(value)?.value?.toDoubleOrNull()?.let { it in grade } == true
    }

    private const val FILTER_SYNTAX = ",{}|"

    private val ORDINALS = listOf("second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth")
}
