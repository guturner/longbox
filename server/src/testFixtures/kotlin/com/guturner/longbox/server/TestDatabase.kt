package com.guturner.longbox.server

import com.guturner.longbox.contract.collecting.dtos.ComicBookDto
import com.guturner.longbox.contract.collecting.mappers.ComicBookMapper
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.DatabaseConfig
import com.guturner.longbox.server.common.instant
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.queryList
import com.guturner.longbox.server.common.querySingle
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.session.persistence.JdbcAuthStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assume
import org.testcontainers.DockerClientFactory
import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.DriverManager
import java.time.Instant
import java.util.UUID

/**
 * One real Postgres for the whole test JVM, migrated by Flyway exactly as production is. Tests call
 * [clean] before each case to get an empty, migrated database. With no Docker running the tests
 * are skipped, not failed, so `gradlew test` still works on a laptop without Docker. Where skipping them would hide
 * something, as in CI, set LONGBOX_REQUIRE_TEST_DATABASE=true and they fail instead.
 *
 * Set LONGBOX_TEST_DATABASE_URL (plus _USER and _PASSWORD) to use a Postgres that's already running instead,
 * such as one on the NAS, or where Docker can't pull images. Each test JVM makes its own database there, named after
 * the one in the URL, so the server's tests and the end-to-end suite can run at once without emptying each other's
 * tables; it's dropped when the JVM exits. Never point it at a server with real data.
 */
object TestDatabase {
    /** Same major version as deploy/local and deploy/synology. */
    private const val IMAGE = "postgres:17-alpine"

    /** Where the test database is, or null when there's none to be had. */
    private val databaseConfig: DatabaseConfig? by lazy {
        val external = System.getenv("LONGBOX_TEST_DATABASE_URL")
        when {
            external != null -> ownDatabaseOn(
                DatabaseConfig(
                    external,
                    System.getenv("LONGBOX_TEST_DATABASE_USER") ?: "postgres",
                    System.getenv("LONGBOX_TEST_DATABASE_PASSWORD") ?: "postgres",
                ),
            )

            !DockerClientFactory.instance().isDockerAvailable() -> null

            else -> {
                val postgres = PostgreSQLContainer(IMAGE).apply { start() } // Ryuk stops it when the JVM exits
                DatabaseConfig(postgres.jdbcUrl, postgres.username, postgres.password)
            }
        }
    }

    /** Makes a database for this JVM alone on the server [shared] points at, and drops it again on the way out. */
    private fun ownDatabaseOn(
        shared: DatabaseConfig,
        suffix: String = ProcessHandle.current().pid().toString(),
    ): DatabaseConfig {
        val name = shared.jdbcUrl.substringAfterLast('/').substringBefore('?') + "_" + suffix
        shared.execute("drop database if exists $name")
        shared.execute("create database $name")
        Runtime.getRuntime().addShutdownHook(Thread { runCatching { shared.execute("drop database if exists $name with (force)") } })
        return shared.copy(
            jdbcUrl =
            shared.jdbcUrl.substringBeforeLast('/') + "/" + name + shared.jdbcUrl.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" },
        )
    }

    private fun DatabaseConfig.execute(sql: String) = DriverManager.getConnection(jdbcUrl, username, password).use { connection ->
        connection.createStatement().use { it.execute(sql) }
    }

    /** A second, empty database, and what drops it while a server is still using it, as if Postgres had gone away. */
    fun disposable(): Pair<DatabaseConfig, () -> Unit> {
        cleanConfig()
        val shared = databaseConfig!!
        val config = ownDatabaseOn(shared, suffix = "gone")
        val name = config.jdbcUrl.substringAfterLast('/').substringBefore('?')
        return config to { shared.execute("drop database $name with (force)") }
    }

    /**
     * A second database that's the test's to break, open for it to break, and what closes it again. Costs a full
     * migration, so it's only for tests about the database refusing something.
     */
    fun breakable(): Triple<DatabaseConfig, Database, () -> Unit> {
        val (config, drop) = disposable()
        val database = Database.connect(config)
        return Triple(config, database) {
            database.close()
            drop()
        }
    }

    private val database: Database? by lazy { databaseConfig?.let(Database::connect) }

    /** The test database's settings, for tests that boot the whole server against it. Empties it first, like [clean]. */
    fun cleanConfig(): DatabaseConfig {
        clean()
        return databaseConfig!!
    }

    /** Empties every table (keeping Flyway's history) and returns the database. */
    fun clean(): Database {
        val db = database
        check(db != null || System.getenv("LONGBOX_REQUIRE_TEST_DATABASE") != "true") {
            "LONGBOX_REQUIRE_TEST_DATABASE is set, but there's no Postgres to test on: Docker isn't running and LONGBOX_TEST_DATABASE_URL isn't set."
        }
        Assume.assumeTrue("Docker isn't available, so the Postgres tests are skipped.", db != null)
        runBlocking {
            db!!.transaction {
                // app_user cascades to auth_token, container and collection_entry.
                val tables = "app_user, catalog_upc, catalog_issue, catalog_creator, catalog_arc, integration_issue_details, integration_story_arc, api_usage"
                prepare("truncate $tables cascade").use { it.execute() }
            }
        }
        return db!!
    }
}

private val payloadJson = Json { ignoreUnknownKeys = true }

suspend fun Database.givenUser(email: String): UUID = JdbcAuthStore(this).upsertUser(googleSub = "google-$email", email = email, displayName = null).id

/** The id of the account that signed in as [email]. */
suspend fun Database.userId(email: String): UUID = transaction {
    checkNotNull(prepare("select id from app_user where email = ?", email).querySingle { it.getObject("id", UUID::class.java) }) { "$email hasn't signed in" }
}

/** Puts an issue in the catalog cache, as a Metron lookup would. */
suspend fun Database.givenCatalogIssue(
    comicBook: ComicBook,
    fetchedAt: Instant = Instant.now(),
) = transaction {
    prepare(
        "insert into catalog_issue (id, payload, fetched_at) values (?, cast(? as jsonb), ?)",
        comicBook.id.value,
        payloadJson.encodeToString(ComicBookDto.serializer(), ComicBookMapper.asComicBookDto(comicBook)),
        fetchedAt,
    ).update()
}

/** Caches a barcode lookup; a null [issueId] is a cached "not found". */
suspend fun Database.givenCachedBarcode(
    code: String,
    issueId: Long?,
    fetchedAt: Instant = Instant.now(),
) = transaction {
    prepare("insert into catalog_upc (code, issue_id, fetched_at) values (?, ?, ?)", code, issueId, fetchedAt).update()
}

suspend fun Database.cachedBarcodes(): Map<String, Long?> = transaction {
    prepare("select code, issue_id from catalog_upc")
        .queryList { rs -> rs.getString("code") to (rs.getObject("issue_id") as Long?) }
        .toMap()
}

/** The bookkeeping columns the domain model doesn't expose. */
data class EntryRow(
    val status: String,
    val attempts: Int,
    val nextAttemptAt: Instant,
    val sortOrder: Int?,
)

suspend fun Database.entryRow(entryId: UUID): EntryRow = transaction {
    prepare("select status, attempts, next_attempt_at, sort_order from collection_entry where id = ?", entryId)
        .querySingle { rs ->
            EntryRow(
                status = rs.getString("status"),
                attempts = rs.getInt("attempts"),
                nextAttemptAt = rs.instant("next_attempt_at")!!,
                sortOrder = rs.getObject("sort_order") as Int?,
            )
        }!!
}

suspend fun Database.rowCount(table: String): Int = transaction {
    // Table names here only ever come from test code.
    prepare("select count(*) from $table").querySingle { it.getInt(1) }!!
}
