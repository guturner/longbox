package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId

/**
 * The same issue or arc's id in another catalog (FEAT-45): Metron records each one's ComicVine id, which is how
 * ComicVine details reach Metron's issues, and how saved arcs move between catalogs.
 */
interface ComicBookCrossReferenceRepository {
    /** The issue's id in [target], or null when the catalog doesn't know it. */
    suspend fun findComicBookIdIn(
        id: ComicBookId,
        target: IntegrationId,
    ): Result<Long?>

    /** [id]'s arc in [target], or null when the catalog doesn't know it. */
    suspend fun findStoryArcIdIn(
        id: StoryArcId,
        target: IntegrationId,
    ): Result<StoryArcId?>
}
