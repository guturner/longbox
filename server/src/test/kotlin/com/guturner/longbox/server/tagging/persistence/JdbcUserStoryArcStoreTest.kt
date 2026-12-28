package com.guturner.longbox.server.tagging.persistence

import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.server.JdbcStores
import com.guturner.longbox.server.rowCount
import com.guturner.longbox.server.tagging.ports.UserStoryArcStore
import com.guturner.longbox.server.tagging.ports.UserStoryArcStoreContract
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** [JdbcUserStoryArcStore] against a real, migrated Postgres: its contract, and what only a database can get wrong. Skipped when there is no database. */
class JdbcUserStoryArcStoreTest : UserStoryArcStoreContract<JdbcStores>(::JdbcStores) {

    private val store: UserStoryArcStore get() = stores.storyArcs
    private val owner: UUID get() = stores.owner

    @Test
    fun testAttachWritesNothingForSomeoneElsesComic() = runTest {
        // Given
        val arc = UUID.randomUUID().also { store.insert(owner, it, UserStoryArcDraft("Reading order")) }
        val theirs = stores.collection.insertPending(stores.stranger, "761941385480", Instant.parse("2026-12-01T00:00:00Z"), clientMutationId = null).first
        val mine = stores.collection.insertPending(owner, "761941385481", Instant.parse("2026-12-01T00:00:00Z"), clientMutationId = null).first

        // When
        store.attach(owner, arc, listOf(theirs, mine))

        // Then: by the rows, since nobody's library would show the stray one
        assertEquals(1, stores.db.rowCount("entry_story_arc"))
    }

    @Test
    fun testTheMigrationAllowsEveryColour() = runTest {
        // Then
        UserStoryArcColor.entries.forEach { store.insert(owner, UUID.randomUUID(), UserStoryArcDraft("Arc ${it.name}", color = it)) }
        assertEquals(UserStoryArcColor.entries.size, store.list(owner).size)
    }

    @Test
    fun testTheMigrationAllowsEverySortField() = runTest {
        // Then
        UserStoryArcSortField.entries.forEach { field ->
            store.saveSort(owner, UserStoryArcSort(field))
            assertEquals(UserStoryArcSort(field), store.sort(owner))
        }
    }
}
