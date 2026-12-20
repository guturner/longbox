package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result

/**
 * The user's own titles and issue numbers for their issues (FEAT-48), kept for the account on the server so every
 * device sorts and searches by them. Each comes with the collection, on every copy of its issue, so a change shows
 * there once the collection refreshes.
 */
interface ComicBookAliasRepository {
    /** Saves [alias] for the user's copies of [comicBookId]; an empty one takes the alias off. */
    suspend fun saveAlias(
        comicBookId: ComicBookId,
        alias: ComicBookAlias,
    ): Result<Unit>
}
