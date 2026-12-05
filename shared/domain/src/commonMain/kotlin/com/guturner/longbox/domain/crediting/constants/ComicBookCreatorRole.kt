package com.guturner.longbox.domain.crediting.constants

enum class ComicBookCreatorRole {
    WRITER,
    ARTIST,
    PENCILLER,
    INKER,
    COLORIST,
    LETTERER,
    COVER_ARTIST,
    EDITOR,
    OTHER,
    ;

    /** Interior art roles. "Filter by artist" should match any of these. */
    val isInteriorArt: Boolean get() = this == ARTIST || this == PENCILLER || this == INKER

    companion object {
        fun fromCatalogName(name: String): ComicBookCreatorRole = when (name.trim().lowercase()) {
            "writer", "script", "plot", "story" -> WRITER
            "artist" -> ARTIST
            "penciller", "pencils" -> PENCILLER
            "inker", "inks" -> INKER
            "colorist", "colors", "colourist" -> COLORIST
            "letterer", "letters" -> LETTERER
            "cover", "cover artist" -> COVER_ARTIST
            "editor", "assistant editor", "group editor", "editor in chief" -> EDITOR
            else -> OTHER
        }
    }
}
