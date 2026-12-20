package com.guturner.longbox.domain.sorting.constants

enum class ComicBookCollectionSortField(val label: String) {
    TITLE("Title"),

    /** The user's alias for the issue's title, else the title itself (FEAT-48). */
    TITLE_ALIAS("Title Alias"),

    ISSUE_NUMBER("Issue Number"),

    /** The user's alias for the issue's number, else the number itself (FEAT-48). */
    ISSUE_NUMBER_ALIAS("Issue Number Alias"),

    WRITER("Writer"),
    ARTIST("Artist"),

    /** The first arc's name as the catalog has it. */
    EVENT("Event / Arc"),

    /** The first arc the user gave an alias, by that alias, else the first arc's own name (FEAT-46). */
    EVENT_ALIAS("Event / Arc Alias"),

    PUBLISHER("Publisher"),
    COVER("Cover"),
    RELEASE_DATE("Release Date"),
    COVER_DATE("Cover Date"),
}
