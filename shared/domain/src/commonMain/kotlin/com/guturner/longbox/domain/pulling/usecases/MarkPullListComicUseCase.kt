package com.guturner.longbox.domain.pulling.usecases

import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.pulling.constants.PullListMarkKind
import com.guturner.longbox.domain.pulling.repositories.PullListRepository

/** Marks a comic in a release week picked up or skipped, or takes the mark off: each tap toggles. */
class MarkPullListComicUseCase(private val pullListRepository: PullListRepository) {
    suspend operator fun invoke(
        weekStart: CalendarDate,
        comicBookId: ComicBookId,
        kind: PullListMarkKind,
    ) = when (kind) {
        PullListMarkKind.PICKED_UP -> pullListRepository.togglePickedUp(weekStart, comicBookId)
        PullListMarkKind.SKIPPED -> pullListRepository.toggleSkipped(weekStart, comicBookId)
    }
}
