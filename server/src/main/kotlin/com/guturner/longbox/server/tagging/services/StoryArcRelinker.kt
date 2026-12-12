package com.guturner.longbox.server.tagging.services

import com.guturner.longbox.domain.collecting.repositories.ComicBookCrossReferenceRepository
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.server.tagging.persistence.UserStoryArcStore
import org.slf4j.LoggerFactory

/**
 * Moves saved catalog arcs to the catalog `integrations.yml` lists first for story arcs (FEAT-45), so switching
 * story arcs to ComicVine keeps every saved Metron arc matching its comics. Metron records each arc's ComicVine
 * id; an arc with no match in [home] stays as it was, and still opens from its own catalog.
 */
class StoryArcRelinker(
    private val store: UserStoryArcStore,
    private val crossReferences: ComicBookCrossReferenceRepository,
    private val home: IntegrationId,
) {
    private val log = LoggerFactory.getLogger(StoryArcRelinker::class.java)

    data class Outcome(
        val moved: Int,
        val unmatched: Int,
        /** The arc was already saved from [home] too, so this copy was left alone. */
        val duplicates: Int,
        /** The lookup failed, such as Metron's budget being spent; the next start tries again. */
        val deferred: Int,
    )

    suspend fun relink(): Outcome {
        var moved = 0
        var unmatched = 0
        var duplicates = 0
        var deferred = 0
        for (saved in store.catalogArcsOutside(home)) {
            when (val match = crossReferences.findStoryArcIdIn(saved.catalogId, home)) {
                is Result.Failure -> {
                    deferred++
                    // A spent budget or rejected keys will refuse the rest too.
                    if (match.error is ApplicationError.RateLimited || match.error == ApplicationError.Unauthorized) break
                }

                is Result.Success -> {
                    val target = match.value
                    when {
                        target == null -> unmatched++
                        store.relink(saved.arcId, target) -> moved++
                        else -> duplicates++
                    }
                }
            }
        }
        val outcome = Outcome(moved, unmatched, duplicates, deferred)
        if (outcome != Outcome(0, 0, 0, 0)) log.info("Saved story arcs moved to {}: {}", home, outcome)
        return outcome
    }
}
