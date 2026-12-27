package com.guturner.longbox.server.sorting.persistence

import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.server.JdbcStores
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.rowCount
import com.guturner.longbox.server.sorting.ports.ContainerStore
import com.guturner.longbox.server.sorting.ports.ContainerStoreContract
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** [JdbcContainerStore] against a real, migrated Postgres: its contract, and what only a database can get wrong. Skipped when there is no database. */
class JdbcContainerStoreTest : ContainerStoreContract<JdbcStores>(::JdbcStores) {

    private val db: Database get() = stores.db
    private val store: ContainerStore get() = stores.containers
    private val owner: UUID get() = stores.owner

    @Test
    fun testDeletingABoxTakesItsDividers() = runTest {
        // Given
        val boxId = UUID.fromString(store.insert(owner, UUID.randomUUID(), "Event Box", ContainerKind.SHORT_BOX).id.value)
        store.insertDivider(owner, boxId, UUID.randomUUID(), ComicBookDividerDraft("A"), position = 0)

        // When
        store.delete(owner, boxId)

        // Then
        assertEquals(0, db.rowCount("container_divider"))
    }
}
