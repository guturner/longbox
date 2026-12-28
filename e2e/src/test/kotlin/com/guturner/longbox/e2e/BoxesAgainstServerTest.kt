package com.guturner.longbox.e2e

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_ADD_ON
import com.guturner.longbox.e2e.Longbox.Companion.ABSOLUTE_BATMAN_UPC
import com.guturner.longbox.testing.ContainerRepositoryContract
import kotlinx.coroutines.flow.first
import kotlin.test.assertIs

/**
 * Boxes, stacks and the shelf, made and changed on one device and found the same on another (FEAT-37, FEAT-47,
 * FIX-99): the apps' own repository against the real server, held to the contract the fakes of it are.
 */
class BoxesAgainstServerTest : ContainerRepositoryContract() {

    override fun onAnAccount(test: suspend Account.() -> Unit) = Longbox.run { SignedInAccount(this, device()).test() }

    private class SignedInAccount(
        private val longbox: Longbox,
        private val phone: AppClient,
    ) : Account {
        override val containers: ContainerRepository = phone.containerRepository

        override suspend fun givenComic(): ComicBookCollectionEntryId {
            assertIs<Result.Success<ComicBookCollectionEntry>>(phone.queueComicBookScan(ABSOLUTE_BATMAN_UPC, ABSOLUTE_BATMAN_ADD_ON))
            return eventually {
                comics().singleOrNull()?.takeIf { it.state != ComicBookCollectionEntryLifecycleState.PENDING && !it.isQueuedOnDevice }?.id
            }
        }

        override suspend fun comics(): List<ComicBookCollectionEntry> {
            assertIs<Result.Success<Unit>>(phone.collectionRepository.refreshComicBookCollection())
            return phone.collectionRepository.observeComicBookCollectionEntries().first()
        }

        override suspend fun onAnotherDevice(): ContainerRepository = longbox.device().containerRepository
    }
}
