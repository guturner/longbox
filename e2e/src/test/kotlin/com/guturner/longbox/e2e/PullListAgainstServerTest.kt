package com.guturner.longbox.e2e

import com.guturner.longbox.domain.pulling.repositories.PullListRepository
import com.guturner.longbox.testing.PullListRepositoryContract

/** The account's pull list (FIX-70): the apps' own repository against the real server, held to the contract the fake of it is. */
class PullListAgainstServerTest : PullListRepositoryContract() {

    override fun onAnAccount(test: suspend Account.() -> Unit) = Longbox.run { SignedInAccount(this, device()).test() }

    private class SignedInAccount(
        private val longbox: Longbox,
        phone: AppClient,
    ) : Account {
        override val pullList: PullListRepository = phone.pullList

        override suspend fun onAnotherDevice(): PullListRepository = longbox.device().pullList
    }
}
