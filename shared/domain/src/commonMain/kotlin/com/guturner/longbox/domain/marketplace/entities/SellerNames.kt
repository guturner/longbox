package com.guturner.longbox.domain.marketplace.entities

/**
 * Marketplace usernames for preferred sellers (FEAT-42). eBay usernames are letters, digits, dots, dashes and
 * underscores; anything else is refused, which also keeps a name from breaking the marketplace's filter syntax.
 */
object SellerNames {
    const val MAX_SELLERS = 10
    private const val MAX_LENGTH = 64
    private val VALID = Regex("""[A-Za-z0-9._-]{1,$MAX_LENGTH}""")

    /** The name trimmed, with any "@" a user typed in front dropped; null when it isn't a valid username. */
    fun normalize(raw: String): String? = raw.trim().removePrefix("@").takeIf { VALID.matches(it) }

    /** [existing] plus [raw], ignoring case for duplicates; unchanged when [raw] is invalid, a repeat, or the list is full. */
    fun add(
        existing: List<String>,
        raw: String,
    ): List<String> {
        val name = normalize(raw) ?: return existing
        if (existing.size >= MAX_SELLERS || existing.any { it.equals(name, ignoreCase = true) }) return existing
        return existing + name
    }
}
