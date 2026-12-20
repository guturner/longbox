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
import java.time.Instant
import java.util.UUID

/**
 * One real Postgres for the whole test JVM, migrated by Flyway exactly as production is. Tests call
 * [clean] before each case to get an empty, migrated database. With no Docker running the tests
 * are skipped, not failed, so `gradlew test` still works on a laptop without Docker.
 */
object TestDatabase {
    /** Same major version as deploy/local and deploy/synology. */
    private const val IMAGE = "postgres:17-alpine"

    private val database: Database? by lazy {
        if (!DockerClientFactory.instance().isDockerAvailable()) return@lazy null
        val postgres = PostgreSQLContainer(IMAGE).apply { start() } // Ryuk stops it when the JVM exits
        Database.connect(DatabaseConfig(postgres.jdbcUrl, postgres.username, postgres.password))
    }

    /** Empties every table (keeping Flyway's history) and returns the database. */
    fun clean(): Database {
        val db = database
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
