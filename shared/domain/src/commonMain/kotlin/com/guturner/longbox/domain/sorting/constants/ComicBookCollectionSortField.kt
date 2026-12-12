package com.guturner.longbox.domain.sorting.constants

enum class ComicBookCollectionSortField(val label: String) {
    TITLE("Title"),
    ISSUE_NUMBER("Issue Number"),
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
