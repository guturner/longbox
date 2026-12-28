package com.guturner.longbox.testing

import kotlinx.coroutines.test.runTest

/** The in-memory pull list the view model and screen tests use, held to the same contract as the real one. */
class FakePullListRepositoryTest : PullListRepositoryContract() {

    override fun onAnAccount(test: suspend Account.() -> Unit) = runTest { InMemoryAccount().test() }

    private class InMemoryAccount : Account {
        override val pullList = FakePullListRepository()
    }
}
