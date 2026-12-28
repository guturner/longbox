package com.guturner.longbox.server.session.persistence

import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.session.ports.ServerIdentityStore
import java.util.UUID

class JdbcServerIdentityStore(private val db: Database) : ServerIdentityStore {
    override suspend fun id(): UUID = db.transaction {
        prepare("insert into server_identity (id) values (?) on conflict (only_row) do nothing", UUID.randomUUID()).update()
        prepare("select id from server_identity").querySingle { it.getObject("id", UUID::class.java) }!!
    }
}
