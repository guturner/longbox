package com.guturner.longbox.server.session.ports

import com.guturner.longbox.server.FakeAuthStore

/** The in-memory store the service and route tests use, held to the same contract as the real one. */
class FakeAuthStoreTest : AuthStoreContract(::FakeAuthStore)
