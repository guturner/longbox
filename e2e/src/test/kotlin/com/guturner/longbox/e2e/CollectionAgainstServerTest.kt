package com.guturner.longbox.e2e

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionRepository
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.scanning.entities.ComicBookBarcode
import com.guturner.longbox.domain.scanning.repositories.ComicBookScanRepository
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.testing.ComicBookCollectionRepositoryContract
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The account's comics: the apps' own offline-first repository against the real server, held to the contract the fakes of it are. */
class CollectionAgainstServerTest : ComicBookCollectionRepositoryContract() {

    override fun onAnAccount(test: suspend Account.() -> Unit) = Longbox.run { SignedInAccount(this, device()).test() }

    private class SignedInAccount(
        private val longbox: Longbox,
        private val phone: AppClient,
    ) : Account {
        override val collection: ComicBookCollectionRepository = phone.collectionRepository
        override val scanner: ComicBookScanRepository = phone.scanRepository

        override suspend fun givenComic(barcode: ComicBookBarcode): ComicBookCollectionEntry {
            assertIs<Result.Success<ComicBookCollectionEntry>>(scanner.queueComicBookScan(barcode))
            return phone.settledCollection().single { it.scannedBarcode == barcode.fullBarcode }
        }

        override suspend fun givenBox(): ContainerId =
            assertIs<Result.Success<Container>>(phone.containerRepository.createContainer("Long Box 1", ContainerKind.LONG_BOX)).value.id

        override suspend fun settled(): List<ComicBookCollectionEntry> {
            val here = phone.settledCollection()
            val elsewhere = longbox.device().settledCollection()
            assertEquals(here, elsewhere)
            return elsewhere
        }
    }
}
