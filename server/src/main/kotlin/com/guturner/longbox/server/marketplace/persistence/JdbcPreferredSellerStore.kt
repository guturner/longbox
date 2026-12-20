package com.guturner.longbox.server.marketplace.persistence

import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.marketplace.ports.PreferredSellerStore
import java.sql.Connection
import java.util.UUID

class JdbcPreferredSellerStore(private val db: Database) : PreferredSellerStore {

    override suspend fun list(userId: UUID): List<String> = db.transaction { read(userId) }

    override suspend fun replace(
        userId: UUID,
        sellers: List<String>,
    ): List<String> = db.transaction {
        prepare("delete from preferred_seller where user_id = ?", userId).update()
        sellers.forEachIndexed { position, username ->
            prepare("insert into preferred_seller (user_id, username, position) values (?, ?, ?)", userId, username, position).update()
        }
        read(userId)
    }

    private fun Connection.read(userId: UUID): List<String> =
        prepare("select username from preferred_seller where user_id = ? order by position", userId).queryList { it.getString("username") }
}
