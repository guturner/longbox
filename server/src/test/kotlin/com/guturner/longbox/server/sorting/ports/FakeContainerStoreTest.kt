package com.guturner.longbox.server.sorting.ports

import com.guturner.longbox.server.FakeStores

/** The in-memory store the service and route tests use, held to the same contract as the real one. */
class FakeContainerStoreTest : ContainerStoreContract<FakeStores>(::FakeStores)
