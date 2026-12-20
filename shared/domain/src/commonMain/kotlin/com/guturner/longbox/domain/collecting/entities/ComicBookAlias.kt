package com.guturner.longbox.domain.collecting.entities

/**
 * The user's own title and issue number for an issue (FEAT-48), to sort and search their copies by, as an arc's
 * alias is for the arc (FEAT-46): "Batman: Rebirth" #1 can file as "Batman" #0.5. The catalog's stay as they are,
 * and either part may be left out. It's the account's, the same on every device, and goes with every copy of the issue.
 */
data class ComicBookAlias(
    val title: String? = null,
    val issueNumber: String? = null,
) {
    /** Neither part set: the issue goes by the catalog's title and number. */
    val isEmpty: Boolean get() = title == null && issueNumber == null

    /**
     * Surrounding spaces trimmed, and a blank part left out, as is one the same as [comic]'s own title or number (as
     * an arc's alias the same as its name is).
     */
    fun trimmed(comic: ComicBook? = null): ComicBookAlias = ComicBookAlias(
        title = title?.trim()?.ifEmpty { null }?.takeUnless { it == comic?.series?.name },
        issueNumber = issueNumber?.trim()?.ifEmpty { null }?.takeUnless { it == comic?.issueNumber?.raw },
    )

    /** Why it can't be saved, as a message for the user; null if it can. Checked on the device and the server alike. */
    val problem: String?
        get() {
            val alias = trimmed()
            return when {
                (alias.title?.length ?: 0) > MAX_LENGTH -> "Title aliases are up to $MAX_LENGTH characters."
                (alias.issueNumber?.length ?: 0) > MAX_ISSUE_NUMBER_LENGTH -> "Issue number aliases are up to $MAX_ISSUE_NUMBER_LENGTH characters."
                else -> null
            }
        }

    companion object {
        /** No alias. */
        val NONE = ComicBookAlias()

        /** The same limit as an arc's alias. */
        const val MAX_LENGTH = 100

        /** Issue numbers are short ("1", "½", "Annual 1"); this leaves room for any of them. */
        const val MAX_ISSUE_NUMBER_LENGTH = 20
    }
}
