package com.guturner.longbox.ui

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.testing.ContainerRepositoryContract
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest

/** The library the screen tests use, held to the same contract as the real one. */
class FakeLibraryTest : ContainerRepositoryContract() {

    override fun onAnAccount(test: suspend Account.() -> Unit) = runTest { InMemoryAccount().test() }

    private class InMemoryAccount : Account {
        override val containers = FakeLibrary()

        override suspend fun givenComic(): ComicBookCollectionEntryId {
            val comic = copyOf(issue("Batman", 1))
            containers.comics.update { it + comic }
            return comic.id
        }

        override suspend fun comics(): List<ComicBookCollectionEntry> = containers.comics.value
    }
}
