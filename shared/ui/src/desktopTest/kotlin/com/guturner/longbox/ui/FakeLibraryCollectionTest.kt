package com.guturner.longbox.ui

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.testing.ComicBookCollectionRepositoryContract
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlin.test.assertIs

/** The comics in the library the screen tests use, held to the same contract as the real ones ([FakeLibraryTest] has its containers). */
class FakeLibraryCollectionTest : ComicBookCollectionRepositoryContract() {

    override fun onAnAccount(test: suspend Account.() -> Unit) = runTest { InMemoryAccount().test() }

    private class InMemoryAccount : Account {
        override val collection = FakeLibrary()
        override val scanner = collection

        override suspend fun givenComic(barcode: ComicBookBarcode): ComicBookCollectionEntry {
            val number = collection.comics.value.size + 1
            val comic = copyOf(issue("Batman", number)).copy(id = ComicBookCollectionEntryId("copy-$number"), scannedBarcode = barcode.fullBarcode)
            collection.comics.update { it + comic }
            return comic
        }

        override suspend fun givenBox() = assertIs<Result.Success<Container>>(collection.createContainer("Long Box 1", ContainerKind.LONG_BOX)).value.id

        override suspend fun settled(): List<ComicBookCollectionEntry> = collection.comics.value
    }
}
