package com.guturner.longbox.e2e

import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import com.guturner.longbox.e2e.Longbox.Companion.SPIDER_MAN_UPC
import com.guturner.longbox.testing.UserStoryArcRepositoryContract
import kotlinx.coroutines.flow.first
import kotlin.test.assertIs

/** The account's arcs (FEAT-33): the apps' own repository against the real server, held to the contract the fake of it is. */
class StoryArcsAgainstServerTest : UserStoryArcRepositoryContract() {

    override fun onAnAccount(test: suspend Account.() -> Unit) = Longbox.run { SignedInAccount(this, device()).test() }

    private class SignedInAccount(
        private val longbox: Longbox,
        private val phone: AppClient,
    ) : Account {
        override val arcs: UserStoryArcRepository = phone.userStoryArcRepository

        override suspend fun givenComic(): ComicBookCollectionEntryId {
            // One in no arc of the catalog's: looking up a comic puts those on the user's list too
            assertIs<Result.Success<ComicBookCollectionEntry>>(phone.queueComicBookScan(SPIDER_MAN_UPC, "00111"))
            return phone.settledCollection().single().id
        }

        override suspend fun arcsOnComics(): Map<ComicBookCollectionEntryId, List<String>> {
            assertIs<Result.Success<Unit>>(phone.collectionRepository.refreshComicBookCollection())
            return phone.collectionRepository.observeComicBookCollectionEntries().first().associate { entry -> entry.id to entry.userStoryArcs.map { it.name } }
        }

        override suspend fun onAnotherDevice(): UserStoryArcRepository = longbox.device().userStoryArcRepository
    }
}
