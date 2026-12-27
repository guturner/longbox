package com.guturner.longbox.server.pulling.ports

import com.guturner.longbox.server.FakeStores

/** The in-memory store the service and route tests use, held to the same contract as the real one. */
class FakePullListStoreTest : PullListStoreContract<FakeStores>(::FakeStores)
