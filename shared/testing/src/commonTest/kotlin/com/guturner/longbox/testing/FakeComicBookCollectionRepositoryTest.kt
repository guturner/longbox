package com.guturner.longbox.testing

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest

/** The in-memory collection the use case, view model and screen tests use, held to the same contract as the real one. */
class FakeComicBookCollectionRepositoryTest : ComicBookCollectionRepositoryContract() {

    override fun onAnAccount(test: suspend Account.() -> Unit) = runTest { InMemoryAccount().test() }

    private class InMemoryAccount : Account {
        override val collection = FakeComicBookCollectionRepository()
        override val scanner = collection

        override suspend fun givenComic(barcode: ComicBookBarcode): ComicBookCollectionEntry {
            val comic = ComicBookCollectionEntry(
                ComicBookCollectionEntryId("comic-${collection.entries.value.size}"),
                barcode.fullBarcode,
                ComicBookCollectionEntryLifecycleState.IN_STACK,
                comicBook = null,
                ownedCoverName = null,
                addedAtEpochMillis = 0,
            )
            collection.entries.update { it + comic }
            return comic
        }

        override suspend fun givenBox() = ContainerId("box")

        override suspend fun settled(): List<ComicBookCollectionEntry> {
            collection.refreshComicBookCollection()
            return collection.entries.value
        }
    }
}
