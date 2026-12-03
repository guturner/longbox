package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.Result

class RefreshComicBookCollectionUseCase(
    private val comicBookCollectionRepository: ComicBookCollectionRepository,
) {
    suspend operator fun invoke(): Result<Unit> = comicBookCollectionRepository.refreshComicBookCollection()
}