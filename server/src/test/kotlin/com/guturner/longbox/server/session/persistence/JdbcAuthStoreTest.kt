package com.guturner.longbox.server.session.persistence

import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.session.ports.AuthStoreContract

/** [JdbcAuthStore] against a real, migrated Postgres. Skipped when there is no database. */
class JdbcAuthStoreTest : AuthStoreContract({ JdbcAuthStore(TestDatabase.clean()) })
