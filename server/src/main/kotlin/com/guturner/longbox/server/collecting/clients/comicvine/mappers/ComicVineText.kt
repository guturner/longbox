package com.guturner.longbox.server.collecting.clients.comicvine.mappers

/**
 * ComicVine writes descriptions in HTML (FEAT-45); the apps show plain text. Paragraphs, line breaks and list
 * items become lines, tables (an issue's list of covers) are dropped, and entities are decoded.
 */
object ComicVineText {
    fun toPlainText(html: String?): String? {
        if (html.isNullOrBlank()) return null
        val text = html
            .replace(TABLE, "")
            .replace(COVER_LIST_HEADING, "")
            .replace(LIST_ITEM, "\n• ")
            .replace(LINE_BREAK, "\n")
            .replace(BLOCK_END, "\n\n")
            .replace(TAG, "")
            .let(::decodeEntities)
            .lines()
            .joinToString("\n") { it.replace(SPACES, " ").trim() }
            .replace(BLANK_LINES, "\n\n")
            .trim()
        return text.ifEmpty { null }
    }

    private fun decodeEntities(text: String): String = ENTITY.replace(text) { match ->
        val entity = match.groupValues[1]
        when {
            entity.startsWith("#x", ignoreCase = true) -> entity.drop(2).toIntOrNull(16)?.let(::codePoint)
            entity.startsWith("#") -> entity.drop(1).toIntOrNull()?.let(::codePoint)
            else -> NAMED[entity.lowercase()]
        } ?: match.value
    }

    private fun codePoint(value: Int): String? = value.takeIf { it in 1..0x10FFFF && it !in 0xD800..0xDFFF }?.let { String(Character.toChars(it)) }

    private val TABLE = Regex("<table\\b.*?</table>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val COVER_LIST_HEADING = Regex("<h[1-6][^>]*>\\s*List of covers.*?</h[1-6]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val LIST_ITEM = Regex("<li\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val LINE_BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val BLOCK_END = Regex("</(p|div|h[1-6]|ul|ol|blockquote)>", RegexOption.IGNORE_CASE)
    private val TAG = Regex("<[^>]+>")
    private val ENTITY = Regex("&(#x[0-9a-f]+|#[0-9]+|[a-z]+);", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("[ \\t\\u00A0]+")
    private val BLANK_LINES = Regex("\n{3,}")
    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "rsquo" to "’", "lsquo" to "‘", "rdquo" to "”", "ldquo" to "“", "hellip" to "…",
        "mdash" to "—", "ndash" to "–",
    )
}
