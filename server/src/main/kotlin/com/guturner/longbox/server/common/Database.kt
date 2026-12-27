package com.guturner.longbox.server.common

import com.guturner.longbox.domain.debugging.entities.DatabaseDiagnostics
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import javax.sql.DataSource
import kotlin.time.measureTime

/**
 * Plain JDBC with parameterised statements only (no string-built SQL), per the OWASP
 * SQL Injection Prevention Cheat Sheet. Kept deliberately small; swap for Exposed later if wanted.
 */
class Database(
    private val dataSource: DataSource,
    /** The last migration run, or null when nobody said. */
    private val schemaVersion: String? = null,
) {

    suspend fun <T> transaction(block: Connection.() -> T): T = withContext(Dispatchers.IO) {
        dataSource.connection.use { connection ->
            connection.autoCommit = false
            try {
                connection.block().also { connection.commit() }
            } catch (e: Throwable) {
                connection.rollback()
                throw e
            }
        }
    }

    /** Whether the database answers, how fast, and how busy the pool is (#155). Says nothing of where it is or why it failed. */
    suspend fun diagnose(): DatabaseDiagnostics {
        val pool = dataSource as? HikariDataSource
        // Read before asking the database, which takes a connection itself.
        val connections = pool?.hikariPoolMXBean
        val active = connections?.activeConnections ?: 0
        val idle = connections?.idleConnections ?: 0
        val waiting = connections?.threadsAwaitingConnection ?: 0
        val responseTime = try {
            measureTime { transaction { prepare("select 1").querySingle { it.getInt(1) } } }
        } catch (_: SQLException) {
            null
        }
        return DatabaseDiagnostics(
            isReachable = responseTime != null,
            responseMillis = responseTime?.inWholeMilliseconds,
            schemaVersion = schemaVersion,
            activeConnections = active,
            idleConnections = idle,
            waitingRequests = waiting,
            maxConnections = pool?.maximumPoolSize ?: 0,
        )
    }

    /** Closes the connection pool, so a server stopped in-process (tests, reloads) gives its connections back. */
    fun close() {
        (dataSource as? AutoCloseable)?.close()
    }

    companion object {
        /** How long a request waits for a connection. Less than the 20 s the apps wait for an answer, so they get the error. */
        private const val CONNECTION_TIMEOUT_MILLIS = 10_000L

        fun connect(config: DatabaseConfig): Database {
            val dataSource = HikariDataSource(
                HikariConfig().apply {
                    jdbcUrl = config.jdbcUrl
                    username = config.username
                    password = config.password
                    maximumPoolSize = 5
                    connectionTimeout = CONNECTION_TIMEOUT_MILLIS
                    isAutoCommit = false
                },
            )
            val flyway = Flyway.configure().dataSource(dataSource).load()
            flyway.migrate()
            return Database(dataSource, schemaVersion = flyway.info().current()?.version?.version)
        }
    }
}

fun Connection.prepare(
    sql: String,
    vararg params: Any?,
): PreparedStatement = prepareStatement(sql).apply {
    params.forEachIndexed { index, value ->
        // pgjdbc maps OffsetDateTime to timestamptz; java.time.Instant is not a JDBC 4.2 type.
        val bound = if (value is Instant) OffsetDateTime.ofInstant(value, ZoneOffset.UTC) else value
        setObject(index + 1, bound)
    }
}

fun ResultSet.instant(column: String): Instant? = getObject(column, OffsetDateTime::class.java)?.toInstant()

fun <T> PreparedStatement.queryList(map: (ResultSet) -> T): List<T> = use { statement ->
    statement.executeQuery().use { rs ->
        buildList { while (rs.next()) add(map(rs)) }
    }
}

fun <T> PreparedStatement.querySingle(map: (ResultSet) -> T): T? = queryList(map).firstOrNull()

fun PreparedStatement.update(): Int = use { it.executeUpdate() }
