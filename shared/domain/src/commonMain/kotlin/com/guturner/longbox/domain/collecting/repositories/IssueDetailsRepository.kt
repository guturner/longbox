package com.guturner.longbox.domain.collecting.repositories

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.IssueDetails
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.Result

/** One provider of issue summaries and story arcs, such as Metron or ComicVine (FEAT-45). */
interface IssueDetailsRepository {
    val source: IntegrationId

    /**
     * What's already known for [comicBooks], without calling the provider: cheap enough for a whole library. A
     * comic missing from the answer hasn't been looked up yet.
     */
    suspend fun cachedIssueDetails(comicBooks: Collection<ComicBook>): Map<ComicBookId, IssueDetails>

    /** Known details, else a lookup with the provider. [IssueDetails.NONE] when it has nothing for the issue. */
    suspend fun findIssueDetails(comicBook: ComicBook): Result<IssueDetails>
}
