package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.repositories.ComicBookAliasRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.map

/**
 * Gives a comic the user's own title and issue number to sort and search by (FEAT-48), or takes them off. Refuses
 * one too long, as an arc's alias is; a part left blank or the same as the catalog's isn't saved.
 */
class SaveComicBookAliasUseCase(private val comicBookAliasRepository: ComicBookAliasRepository) {
    suspend operator fun invoke(
        comic: ComicBook,
        alias: ComicBookAlias,
    ): Result<ComicBookAlias> {
        alias.problem?.let { return Result.Failure(ApplicationError.InvalidInput(it)) }
        val saved = alias.trimmed(comic)
        return comicBookAliasRepository.saveAlias(comic.id, saved).map { saved }
    }
}
