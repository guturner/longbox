package com.guturner.longbox.server

import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.server.collecting.persistence.JdbcCollectionStore
import com.guturner.longbox.server.collecting.ports.ComicBookCollectionStore
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.pulling.persistence.JdbcPullListStore
import com.guturner.longbox.server.pulling.ports.PullListStore
import com.guturner.longbox.server.sorting.persistence.JdbcContainerStore
import com.guturner.longbox.server.sorting.ports.ContainerStore
import com.guturner.longbox.server.tagging.persistence.JdbcUserStoryArcStore
import com.guturner.longbox.server.tagging.ports.UserStoryArcStore
import kotlinx.coroutines.runBlocking
import java.util.UUID

/**
 * The stores of one empty database with two accounts in it: what each `*StoreContract` runs against. The contracts run
 * once with [JdbcStores] and once with [FakeStores], so a fake the service tests rely on can't drift from the real one.
 */
interface Stores {
    val collection: ComicBookCollectionStore
    val containers: ContainerStore
    val storyArcs: UserStoryArcStore
    val pullLists: PullListStore
    val owner: UUID
    val stranger: UUID

    /** Puts [comicBook] in the catalog's cache, as looking it up would. */
    suspend fun givenCatalogIssue(comicBook: ComicBook)
}

/** The real stores, on a real Postgres migrated by Flyway. Tests are skipped when there's none. */
class JdbcStores : Stores {
    val db: Database = TestDatabase.clean()
    override val collection = JdbcCollectionStore(db)
    override val containers = JdbcContainerStore(db)
    override val storyArcs = JdbcUserStoryArcStore(db)
    override val pullLists = JdbcPullListStore(db)
    override val owner = runBlocking { db.givenUser("guy@example.com") }
    override val stranger = runBlocking { db.givenUser("stranger@example.com") }

    override suspend fun givenCatalogIssue(comicBook: ComicBook) {
        db.givenCatalogIssue(comicBook)
    }
}

/** The in-memory stores the service and route tests use, sharing one collection. */
class FakeStores : Stores {
    override val collection = FakeComicBookCollectionStore()
    override val containers = FakeContainerStore(collection)
    override val storyArcs = FakeUserStoryArcStore(collection)
    override val pullLists = FakePullListStore()
    override val owner: UUID = UUID.randomUUID()
    override val stranger: UUID = UUID.randomUUID()

    override suspend fun givenCatalogIssue(comicBook: ComicBook) {
        collection.catalog[comicBook.id.value] = comicBook
    }
}
