package com.guturner.longbox.domain.marketplace.entities

/**
 * The comic industry's letter grades, with the band of the 10-point scale each covers (CGC/CBCS
 * numbering: 9.8 is NM/M, 9.4 NM, 8.0 VF, 6.0 FN, and so on). Listings that carry a numeric grade are
 * matched by falling inside a band (FEAT-42).
 */
enum class ComicBookGrade(
    val abbreviation: String,
    val label: String,
    val lowest: Double,
    val highest: Double,
) {
    MINT("M", "Mint", 9.9, 10.0),
    NEAR_MINT("NM", "Near Mint", 9.2, 9.8),
    VERY_FINE("VF", "Very Fine", 7.5, 9.0),
    FINE("FN", "Fine", 5.5, 7.0),
    VERY_GOOD("VG", "Very Good", 3.5, 5.0),
    GOOD("GD", "Good", 1.8, 3.0),
    FAIR("FR", "Fair", 1.0, 1.5),
    POOR("PR", "Poor", 0.5, 0.5),
    ;

    /** True when a numeric grade (e.g. 9.4) falls in this band. */
    operator fun contains(numeric: Double): Boolean = numeric in lowest..highest

    companion object {
        /** The band a numeric grade belongs to, or null for a number off the 0.5-10.0 scale. */
        fun forNumeric(numeric: Double): ComicBookGrade? = entries.firstOrNull { numeric in it }
    }
}
