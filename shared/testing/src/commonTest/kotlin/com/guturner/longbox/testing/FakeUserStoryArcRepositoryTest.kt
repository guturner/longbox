package com.guturner.longbox.testing

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest

/** The in-memory repository the use case, view model and screen tests use, held to the same contract as the real one. */
class FakeUserStoryArcRepositoryTest : UserStoryArcRepositoryContract() {

    override fun onAnAccount(test: suspend Account.() -> Unit) = runTest { InMemoryAccount().test() }

    private class InMemoryAccount : Account {
        private val collection = FakeComicBookCollectionRepository()
        override val arcs = FakeUserStoryArcRepository(collection)

        override suspend fun givenComic(): ComicBookCollectionEntryId {
            val id = ComicBookCollectionEntryId("comic-${collection.entries.value.size}")
            collection.entries.update {
                it + ComicBookCollectionEntry(id, "75960609558200111", ComicBookCollectionEntryLifecycleState.IN_STACK, null, null, addedAtEpochMillis = 0)
            }
            return id
        }

        override suspend fun arcsOnComics(): Map<ComicBookCollectionEntryId, List<String>> {
            collection.refreshComicBookCollection()
            return collection.entries.value.associate { entry -> entry.id to entry.userStoryArcs.map { it.name } }
        }
    }
}
