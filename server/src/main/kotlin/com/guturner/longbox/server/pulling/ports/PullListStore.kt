package com.guturner.longbox.server.pulling.ports

import com.guturner.longbox.domain.pulling.entities.PullList
import com.guturner.longbox.domain.pulling.entities.PullListChange
import java.time.LocalDate
import java.util.UUID

/** Where the account's pull list is kept. Declared here, by the service that needs it, and implemented in persistence. */
interface PullListStore {
    /** The user's pull list: entries in the order they were first added, marks by week. */
    suspend fun load(userId: UUID): PullList

    /**
     * Applies [changes] in order, all or nothing, and drops marks for weeks before [keepMarksFrom].
     * Returns the pull list as it now stands.
     */
    suspend fun apply(
        userId: UUID,
        changes: List<PullListChange>,
        keepMarksFrom: LocalDate,
    ): PullList
}
