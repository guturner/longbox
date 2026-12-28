package com.guturner.longbox.testing

import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.repositories.ComicBookAliasRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import kotlinx.coroutines.CompletableDeferred

/** The user's comic aliases (FEAT-48), by comic. [gate] holds saves back, [error] fails them. */
class FakeComicBookAliasRepository : ComicBookAliasRepository {
    /** What each comic is called instead; one whose alias was taken off isn't here. */
    val aliases = mutableMapOf<ComicBookId, ComicBookAlias>()

    /** Saves sent, for a test that a second tap sends nothing. */
    var saveCount = 0
    var error: ApplicationError? = null
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun saveAlias(
        comicBookId: ComicBookId,
        alias: ComicBookAlias,
    ): Result<Unit> {
        saveCount++
        gate?.await()
        error?.let { return Result.Failure(it) }
        if (alias.isEmpty) aliases -= comicBookId else aliases[comicBookId] = alias
        return Result.Success(Unit)
    }
}
