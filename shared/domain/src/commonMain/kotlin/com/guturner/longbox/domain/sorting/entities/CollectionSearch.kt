package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases

/*
 * Collection-wide search on the shelves (FEAT-35).
 *
 * A query is clauses joined by AND, case-insensitive:
 *   publisher IS DC Comics AND issue BETWEEN 30 AND 50
 *   writer CONTAINS king AND year >= 2020
 *   character IS Batman                     (FEAT-49)
 *   barcode = 76194134182900111
 *   batman                                  (no field: matches anywhere)
 * A value runs until an AND that starts the next clause (one followed by a field name), so
 * "series is Batman and Robin" needs no quotes; quotes work too: series is "Batman and Robin".
 */

/** What a clause can search on, by the names a user may type. */
enum class SearchField(
    val label: String,
    val names: List<String>,
    val kind: Kind,
) {
    PUBLISHER("publisher", listOf("publisher"), Kind.TEXT),
    SERIES("series", listOf("series", "title"), Kind.TEXT),
    ISSUE("issue", listOf("issue", "issuenumber", "number", "#"), Kind.ISSUE),
    WRITER("writer", listOf("writer"), Kind.TEXT),
    ARTIST("artist", listOf("artist"), Kind.TEXT),
    CREATOR("creator", listOf("creator"), Kind.TEXT),
    ARC("arc", listOf("arc", "event", "storyarc"), Kind.TEXT),
    CHARACTER("character", listOf("character", "characters"), Kind.TEXT),
    YEAR("year", listOf("year"), Kind.NUMBER),
    CONTAINER("container", listOf("container", "box"), Kind.TEXT),
    BARCODE("barcode", listOf("barcode", "upc"), Kind.BARCODE),
    ;

    enum class Kind { TEXT, ISSUE, NUMBER, BARCODE }

    /** The operators that make sense for this field, in the order they're suggested. */
    val operators: List<SearchOperator>
        get() = when (kind) {
            Kind.TEXT -> listOf(SearchOperator.IS, SearchOperator.CONTAINS, SearchOperator.IS_NOT)

            Kind.ISSUE, Kind.NUMBER -> listOf(
                SearchOperator.IS,
                SearchOperator.BETWEEN,
                SearchOperator.AT_LEAST,
                SearchOperator.AT_MOST,
                SearchOperator.MORE_THAN,
                SearchOperator.LESS_THAN,
                SearchOperator.IS_NOT,
            )

            Kind.BARCODE -> listOf(SearchOperator.EQUALS, SearchOperator.CONTAINS)
        }

    companion object {
        fun named(name: String): SearchField? = entries.firstOrNull { name.lowercase() in it.names }
    }
}

enum class SearchOperator(val text: String) {
    IS("IS"),
    IS_NOT("IS NOT"),
    EQUALS("="),
    NOT_EQUALS("!="),
    CONTAINS("CONTAINS"),
    BETWEEN("BETWEEN"),
    MORE_THAN(">"),
    LESS_THAN("<"),
    AT_LEAST(">="),
    AT_MOST("<="),
}

sealed interface SearchClause {
    /** Text with no field: matches a comic if any of its searchable text contains it. */
    data class Anywhere(val text: String) : SearchClause

    data class Compare(
        val field: SearchField,
        val operator: SearchOperator,
        val value: String,
        /** BETWEEN's upper bound. */
        val upTo: String? = null,
    ) : SearchClause
}

/**
 * A parsed query. [clauses] are the complete ones; a clause still being typed (a field with no operator or
 * value yet) is left out, so the shelves keep showing the last complete search while the user types.
 */
data class SearchQuery(
    val clauses: List<SearchClause>,
    /** Why part of the query can't be used, for a hint under the search bar. */
    val problem: String? = null,
) {
    val isEmpty: Boolean get() = clauses.isEmpty()
}

/** A completion offered below the search bar: [label] is shown, keywords in capitals and values as they are; [text] replaces the whole query when picked. */
data class SearchSuggestion(
    val label: String,
    val text: String,
)

/** Where a search's matches are: how many in each container (null = in no container). */
data class SearchResult(
    val matchCount: Int,
    val matchesByContainer: Map<ContainerId?, Int>,
) {
    val containerIds: Set<ContainerId> get() = matchesByContainer.keys.filterNotNull().toSet()
    val unsortedCount: Int get() = matchesByContainer[null] ?: 0
}

object CollectionSearch {

    private data class Token(
        val text: String,
        val start: Int,
        val end: Int,
        val quoted: Boolean,
    ) {
        fun isWord(word: String) = !quoted && text.equals(word, ignoreCase = true)
    }

    private val tokenPattern = Regex(""""[^"]*"?|>=|<=|!=|[=<>]|[^\s=<>!"]+""")

    private fun tokenize(text: String): List<Token> = tokenPattern.findAll(text).map { m ->
        val quoted = m.value.startsWith('"')
        Token(if (quoted) m.value.trim('"') else m.value, m.range.first, m.range.last + 1, quoted)
    }.toList()

    private fun isField(token: Token?) = token != null && !token.quoted && SearchField.named(token.text) != null

    /**
     * An AND that ends a clause: one followed by a field, or the last word (the next clause is being typed).
     * While [typing], also one followed by the start of a field name as the last word ("… AND iss").
     */
    private fun endsClause(
        tokens: List<Token>,
        i: Int,
        typing: Boolean,
    ): Boolean {
        if (!tokens[i].isWord("and")) return false
        val next = tokens.getOrNull(i + 1) ?: return true
        return isField(next) || (typing && i + 1 == tokens.lastIndex && !next.quoted && isFieldPrefix(next.text))
    }

    private fun isFieldPrefix(word: String) = SearchField.entries.any { f -> f.names.any { it.startsWith(word, ignoreCase = true) } }

    private fun operatorAt(
        tokens: List<Token>,
        i: Int,
    ): Pair<SearchOperator, Int>? {
        val t = tokens.getOrNull(i) ?: return null
        if (t.quoted) return null
        return when (t.text.lowercase()) {
            "is" -> if (tokens.getOrNull(i + 1)?.isWord("not") == true) SearchOperator.IS_NOT to 2 else SearchOperator.IS to 1
            "=" -> SearchOperator.EQUALS to 1
            "!=" -> SearchOperator.NOT_EQUALS to 1
            "contains" -> SearchOperator.CONTAINS to 1
            "between" -> SearchOperator.BETWEEN to 1
            ">" -> SearchOperator.MORE_THAN to 1
            "<" -> SearchOperator.LESS_THAN to 1
            ">=" -> SearchOperator.AT_LEAST to 1
            "<=" -> SearchOperator.AT_MOST to 1
            else -> null
        }
    }

    /** One clause's place in the text, for both parsing and suggesting. */
    private data class Span(
        val field: SearchField?,
        val fieldToken: Token?,
        val operator: SearchOperator?,
        /** Index of the first token after the operator (or after the field / clause start). */
        val valueFrom: Int,
        /** Exclusive end of the clause's tokens. */
        val until: Int,
        /** For BETWEEN: index of the AND between the bounds, if typed. */
        val betweenAnd: Int?,
    )

    private fun spans(
        tokens: List<Token>,
        typing: Boolean = false,
    ): List<Span> {
        val spans = mutableListOf<Span>()
        var i = 0
        while (i < tokens.size) {
            val start = i
            val field = tokens[i].takeIf { isField(it) }?.let { SearchField.named(it.text) }
            var op: SearchOperator? = null
            var betweenAnd: Int? = null
            if (field != null) {
                i++
                operatorAt(tokens, i)?.let { (o, n) ->
                    op = o
                    i += n
                }
                if (op == SearchOperator.BETWEEN) {
                    var j = i
                    while (j < tokens.size && !tokens[j].isWord("and")) j++
                    if (j < tokens.size) betweenAnd = j
                    i = if (j < tokens.size) j + 1 else j
                }
            }
            val valueFrom = if (op == SearchOperator.BETWEEN) start + 2 else i
            while (i < tokens.size && !endsClause(tokens, i, typing)) i++
            spans += Span(field, tokens[start].takeIf { field != null }, op, valueFrom, i, betweenAnd)
            if (i < tokens.size) i++ // the AND
        }
        return spans
    }

    private fun join(
        tokens: List<Token>,
        from: Int,
        until: Int,
    ) = tokens.subList(from.coerceAtMost(until), until).joinToString(" ") { it.text }.trim()

    fun parse(text: String): SearchQuery {
        val tokens = tokenize(text)
        val clauses = mutableListOf<SearchClause>()
        var problem: String? = null
        for (span in spans(tokens)) {
            val field = span.field
            when {
                field == null -> join(tokens, span.valueFrom, span.until).takeIf { it.isNotEmpty() }?.let { clauses += SearchClause.Anywhere(it) }

                span.operator == null -> {
                    // "publisher" alone is still being typed; "publisher dc" is missing its operator.
                    if (span.until > span.valueFrom) problem = "Add IS, CONTAINS or another operator after \"${field.label}\""
                }

                !allowed(field, span.operator) -> problem = "\"${field.label}\" can't use ${span.operator.text}"

                span.operator == SearchOperator.BETWEEN -> {
                    val low = span.betweenAnd?.let { join(tokens, span.valueFrom, it) } ?: join(tokens, span.valueFrom, span.until)
                    val high = span.betweenAnd?.let { join(tokens, it + 1, span.until) }.orEmpty()
                    if (low.isNotEmpty() && high.isNotEmpty()) clauses += SearchClause.Compare(field, SearchOperator.BETWEEN, low, high)
                }

                else -> join(tokens, span.valueFrom, span.until).takeIf { it.isNotEmpty() }?.let { value ->
                    if (field.kind == SearchField.Kind.NUMBER && value.toIntOrNull() == null) {
                        problem = "\"${field.label}\" needs a number"
                    } else {
                        clauses += SearchClause.Compare(field, span.operator, value)
                    }
                }
            }
        }
        return SearchQuery(clauses, problem)
    }

    /** IS / IS NOT and = / != work on every field; the rest only where [SearchField.operators] lists them. */
    private fun allowed(
        field: SearchField,
        operator: SearchOperator,
    ) = operator in field.operators || operator in setOf(SearchOperator.IS, SearchOperator.IS_NOT, SearchOperator.EQUALS, SearchOperator.NOT_EQUALS)

    /**
     * The values a comic has for [field]; empty when it has none (an unresolved scan has only its barcode, and a comic
     * added by its title may have no barcode, FEAT-55). Its arcs
     * go by their names and the user's [aliases] for them alike (FEAT-46), as its title and issue number go by the
     * catalog's and the user's own for the issue (FEAT-48).
     */
    internal fun valuesOf(
        entry: ComicBookCollectionEntry,
        field: SearchField,
        aliases: StoryArcAliases = StoryArcAliases.NONE,
    ): List<String> {
        val comic = entry.comicBook
        return when (field) {
            SearchField.PUBLISHER -> listOfNotNull(comic?.publisher?.name)
            SearchField.SERIES -> listOfNotNull(comic?.series?.name, comic?.title, comic?.let { entry.alias.title })
            SearchField.ISSUE -> listOfNotNull(comic?.issueNumber?.raw, comic?.let { entry.alias.issueNumber })
            SearchField.WRITER -> comic?.writers?.map { it.name }.orEmpty()
            SearchField.ARTIST -> comic?.artists?.map { it.name }.orEmpty()
            SearchField.CREATOR -> comic?.credits?.map { it.comicBookCreator.name }.orEmpty()
            SearchField.ARC -> comic?.storyArcs?.map { it.name }.orEmpty() + entry.userStoryArcs.map { it.name } + aliases.aliasesOf(entry)
            SearchField.CHARACTER -> comic?.characters?.map { it.name }.orEmpty()
            SearchField.YEAR -> listOfNotNull((comic?.storeDate ?: comic?.coverDate)?.year?.toString())
            SearchField.CONTAINER -> listOfNotNull(entry.containerName)
            SearchField.BARCODE -> listOfNotNull(entry.scannedBarcode)
        }
    }

    private fun compareValues(
        field: SearchField,
        have: String,
        want: String,
    ): Int? = when (field.kind) {
        SearchField.Kind.ISSUE -> ComicBookIssueNumber(have).compareTo(ComicBookIssueNumber(want))
        SearchField.Kind.NUMBER -> want.toIntOrNull()?.let { w -> have.toIntOrNull()?.compareTo(w) }
        else -> have.compareTo(want, ignoreCase = true)
    }

    private fun barcodeMatches(
        have: String,
        want: String,
    ): Boolean {
        val digits = want.filter(Char::isDigit)
        // A 12-digit UPC without its 5-digit add-on matches every issue it's printed on.
        return digits.isNotEmpty() && (have == digits || (digits.length <= 12 && have.startsWith(digits)))
    }

    fun matches(
        entry: ComicBookCollectionEntry,
        clause: SearchClause,
        aliases: StoryArcAliases = StoryArcAliases.NONE,
    ): Boolean = when (clause) {
        is SearchClause.Anywhere -> {
            val haystack = SearchField.entries.flatMap { valuesOf(entry, it, aliases) }
            clause.text.split(' ').filter { it.isNotBlank() }.all { word -> haystack.any { it.contains(word, ignoreCase = true) } }
        }

        is SearchClause.Compare -> {
            val values = valuesOf(entry, clause.field, aliases)
            val f = clause.field
            when (clause.operator) {
                SearchOperator.CONTAINS -> values.any { it.contains(clause.value, ignoreCase = true) }

                SearchOperator.IS, SearchOperator.EQUALS ->
                    if (f.kind ==
                        SearchField.Kind.BARCODE
                    ) {
                        values.any { barcodeMatches(it, clause.value) }
                    } else {
                        values.any { compareValues(f, it, clause.value) == 0 }
                    }

                SearchOperator.IS_NOT, SearchOperator.NOT_EQUALS ->
                    values.none { if (f.kind == SearchField.Kind.BARCODE) barcodeMatches(it, clause.value) else compareValues(f, it, clause.value) == 0 }

                SearchOperator.BETWEEN -> values.any { v ->
                    val lo = compareValues(f, v, clause.value)
                    val hi = compareValues(f, v, clause.upTo.orEmpty())
                    lo != null && hi != null && lo >= 0 && hi <= 0
                }

                SearchOperator.MORE_THAN -> values.any { (compareValues(f, it, clause.value) ?: 0) > 0 }

                SearchOperator.LESS_THAN -> values.any { (compareValues(f, it, clause.value) ?: 0) < 0 }

                SearchOperator.AT_LEAST -> values.any { compareValues(f, it, clause.value)?.let { c -> c >= 0 } == true }

                SearchOperator.AT_MOST -> values.any { compareValues(f, it, clause.value)?.let { c -> c <= 0 } == true }
            }
        }
    }

    fun matches(
        entry: ComicBookCollectionEntry,
        query: SearchQuery,
        aliases: StoryArcAliases = StoryArcAliases.NONE,
    ): Boolean = query.clauses.all { matches(entry, it, aliases) }

    /** Where [query]'s matches are; null when there's nothing to search for. */
    fun search(
        entries: List<ComicBookCollectionEntry>,
        query: SearchQuery,
        aliases: StoryArcAliases = StoryArcAliases.NONE,
    ): SearchResult? {
        if (query.isEmpty) return null
        val hits = entries.filter { matches(it, query, aliases) }
        return SearchResult(hits.size, hits.groupingBy { it.containerId }.eachCount())
    }

    /** Most suggestions shown at once. */
    const val MAX_SUGGESTIONS = 8

    /**
     * Look-ahead completions for what's being typed at the end of [text]: field names, then the operators that
     * fit the field, then values from the collection (most common first), then AND to start the next clause.
     */
    fun suggest(
        text: String,
        entries: List<ComicBookCollectionEntry>,
        aliases: StoryArcAliases = StoryArcAliases.NONE,
    ): List<SearchSuggestion> {
        val tokens = tokenize(text)
        val trailingSpace = text.isNotEmpty() && text.last().isWhitespace()
        val last = tokens.lastOrNull()
        val span = spans(tokens, typing = true).lastOrNull()
        val and = SearchSuggestion("AND", text.withSpace() + "AND ")

        fun fields(
            partial: String,
            before: String,
        ) = SearchField.entries
            .filter { f -> f.names.any { it.startsWith(partial, ignoreCase = true) } }
            .map { SearchSuggestion(it.label.uppercase(), before + it.label.uppercase() + " ") }

        val suggestions = when {
            // Nothing yet, or just after an AND that ends a clause: which field?
            span == null || span.until < tokens.size -> fields("", text.withSpace())

            // The first word of a clause, still being typed: a field name, or free text.
            !trailingSpace && span.until - (span.fieldToken?.let { tokens.indexOf(it) } ?: span.valueFrom) == 1 &&
                span.operator == null -> fields(last!!.text, text.substring(0, last.start))

            // A field with no operator yet (maybe half typed).
            span.field != null && span.operator == null -> {
                val partial = if (trailingSpace) "" else last!!.text
                val before = if (trailingSpace) text else text.substring(0, last!!.start)
                span.field.operators.filter { it.text.startsWith(partial, ignoreCase = true) }
                    .map { SearchSuggestion("${span.field.label} ${it.text}".uppercase(), before + it.text + " ") }
            }

            // BETWEEN with its first bound: the AND between the bounds.
            span.operator == SearchOperator.BETWEEN && span.betweenAnd == null ->
                if (trailingSpace && span.until > span.valueFrom) listOf(SearchSuggestion("AND", text + "AND ")) else emptyList()

            // Typing a value: the collection's own values for the field, those starting with it and most common first.
            span.field != null -> {
                // For BETWEEN, the value being typed is the upper bound.
                val from = span.betweenAnd?.let { it + 1 } ?: span.valueFrom
                val valueStart = tokens.getOrNull(from)?.start ?: text.length
                val prefix = text.substring(0, valueStart).withSpace()
                val typed = text.substring(valueStart).trim().trim('"')
                val values = valuesIn(entries, span.field, aliases)
                    .filter { (v, _) -> v.contains(typed, ignoreCase = true) && !v.equals(typed, ignoreCase = true) }
                    .sortedWith(compareBy<Pair<String, Int>> { !it.first.startsWith(typed, ignoreCase = true) }.thenByDescending { it.second })
                    .map { (v, _) -> SearchSuggestion(v, prefix + quoteIfNeeded(v) + " ") }
                if (typed.isNotEmpty() && trailingSpace) listOf(and) + values else values
            }

            // Free text, finished with a space: join a clause.
            trailingSpace -> listOf(and)

            else -> emptyList()
        }
        return suggestions.take(MAX_SUGGESTIONS)
    }

    private fun String.withSpace() = if (isEmpty() || last().isWhitespace()) this else "$this "

    /** Values with " and " in them would be cut at the AND if a field name followed, so they're quoted. */
    private fun quoteIfNeeded(value: String) = if (Regex("""\band\b""", RegexOption.IGNORE_CASE).containsMatchIn(value)) "\"$value\"" else value

    /** Each distinct value of [field] in the collection, with how many comics have it. Issue, year and barcode aren't offered. */
    private fun valuesIn(
        entries: List<ComicBookCollectionEntry>,
        field: SearchField,
        aliases: StoryArcAliases,
    ): List<Pair<String, Int>> {
        if (field.kind != SearchField.Kind.TEXT) return emptyList()
        return entries.flatMap { e -> valuesOf(e, field, aliases).distinct() }
            .groupingBy { it }.eachCount().toList()
    }
}
