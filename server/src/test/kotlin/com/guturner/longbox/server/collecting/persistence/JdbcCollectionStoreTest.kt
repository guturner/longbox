package com.guturner.longbox.server.collecting.persistence

import com.guturner.longbox.domain.collecting.constants.CatalogLookupAction
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.JdbcStores
import com.guturner.longbox.server.cachedBarcodes
import com.guturner.longbox.server.collecting.ports.ComicBookCollectionStore
import com.guturner.longbox.server.collecting.ports.ComicBookCollectionStoreContract
import com.guturner.longbox.server.collecting.ports.QueuedScan
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.common.prepare
import com.guturner.longbox.server.common.update
import com.guturner.longbox.server.entryRow
import com.guturner.longbox.server.givenCachedBarcode
import com.guturner.longbox.server.givenCatalogIssue
import kotlinx.coroutines.test.runTest
import java.sql.SQLException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [JdbcCollectionStore] against a real, migrated Postgres: its contract, and what only a database can get wrong, the scan queue above all. Skipped when there is no database. */
class JdbcCollectionStoreTest : ComicBookCollectionStoreContract<JdbcStores>(::JdbcStores) {

    private val db: Database get() = stores.db
    private val store: ComicBookCollectionStore get() = stores.collection
    private val owner: UUID get() = stores.owner
    private val stranger: UUID get() = stores.stranger

    private val addedAt = Instant.parse("2026-12-04T12:00:00Z")

    /**
     * Comfortably after the database's now(), which insertPending uses for next_attempt_at.
     * Millisecond precision, so it survives Postgres's microsecond timestamps unchanged.
     */
    private val later get() = Instant.now().truncatedTo(ChronoUnit.MILLIS).plusSeconds(60)

    @Test
    fun testInsertPendingRescanOfFailedLookupClearsOnlyThatSeriesNegativeCache() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 7))
        db.givenCachedBarcode(BARCODE, issueId = null)
        db.givenCachedBarcode("${BARCODE}00211", issueId = null)
        db.givenCachedBarcode("${BARCODE}00311", issueId = 7)
        db.givenCachedBarcode(OTHER_BARCODE, issueId = null)
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.markNotFound(entryId, retryAt = later)

        // When
        store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // Then
        assertEquals(mapOf("${BARCODE}00311" to 7L, OTHER_BARCODE to null), db.cachedBarcodes())
    }

    @Test
    fun testPingReturnsTrue() = runTest {
        // When / Then
        assertTrue(store.ping())
    }

    @Test
    fun testClaimNextDueClaimsAPendingScanOnce() = runTest {
        // Given
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        val now = later

        // When
        val claimed = store.claimNextDue(now, maxNotFoundRetries = 3)
        val claimedAgain = store.claimNextDue(now, maxNotFoundRetries = 3)

        // Then
        assertEquals(QueuedScan(entryId, owner, BARCODE, 0, ComicBookCollectionEntryLifecycleState.PENDING), claimed)
        assertNull(claimedAgain, "the claim pushes the scan out so a second worker doesn't take it")
        assertEquals(now.plusSeconds(120), db.entryRow(entryId).nextAttemptAt)
    }

    @Test
    fun testClaimNextDueSkipsScansNotYetDue() = runTest {
        // Given
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.reschedule(entryId, retryAt = later.plusSeconds(3_600), countAttempt = false)

        // When
        val claimed = store.claimNextDue(later, maxNotFoundRetries = 3)

        // Then
        assertNull(claimed)
    }

    @Test
    fun testClaimNextDueRetriesFailedLookupsUntilTheLimit() = runTest {
        // Given
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        val retryAt = later
        store.markNotFound(entryId, retryAt)

        // When
        val underLimit = store.claimNextDue(retryAt, maxNotFoundRetries = 2)
        store.markNotFound(entryId, retryAt)
        val atLimit = store.claimNextDue(retryAt, maxNotFoundRetries = 2)

        // Then
        assertEquals(QueuedScan(entryId, owner, BARCODE, 1, ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED), underLimit)
        assertNull(atLimit)
        assertEquals(2, db.entryRow(entryId).attempts)
    }

    @Test
    fun testRescheduleCountsAnAttemptOnlyWhenAsked() = runTest {
        // Given
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        val retryAt = later

        // When
        store.reschedule(entryId, retryAt, countAttempt = false)
        store.reschedule(entryId, retryAt, countAttempt = true)

        // Then
        val row = db.entryRow(entryId)
        assertEquals(1, row.attempts)
        assertEquals(retryAt, row.nextAttemptAt)
        assertEquals("PENDING", row.status)
    }

    @Test
    fun testMarkNotFoundFailsTheLookupAndSchedulesARetry() = runTest {
        // Given
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        val retryAt = later.plusSeconds(3_600)

        // When
        store.markNotFound(entryId, retryAt)

        // Then
        assertEquals(ComicBookCollectionEntryLifecycleState.LOOKUP_FAILED, store.find(owner, entryId)!!.state)
        val row = db.entryRow(entryId)
        assertEquals(1, row.attempts)
        assertEquals(retryAt, row.nextAttemptAt)
    }

    private companion object {
        const val BARCODE = "761941385480"
        const val OTHER_BARCODE = "75960609558200111"
        const val PERIODICAL_BARCODE = "07148602498902"
    }

    @Test
    fun testAPausedLookupIsNotClaimedUntilResumed() = runTest {
        // Given (FEAT-52)
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // When
        val byStranger = store.controlLookup(stranger, entryId, CatalogLookupAction.PAUSE)
        val paused = store.controlLookup(owner, entryId, CatalogLookupAction.PAUSE)

        // Then
        assertEquals(false to true, byStranger to paused)
        assertEquals(true, store.find(owner, entryId)?.isLookupPaused)
        assertNull(store.claimNextDue(later, maxNotFoundRetries = 3))

        // When
        store.controlLookup(owner, entryId, CatalogLookupAction.RESUME)

        // Then
        assertEquals(false, store.find(owner, entryId)?.isLookupPaused)
        assertEquals(entryId, store.claimNextDue(later, maxNotFoundRetries = 3)?.entryId)
    }

    @Test
    fun testAStoppedLookupIsNeverRetriedUntilScannedAgain() = runTest {
        // Given (FEAT-52)
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // When
        store.controlLookup(owner, entryId, CatalogLookupAction.STOP)

        // Then
        assertEquals("LOOKUP_FAILED", db.entryRow(entryId).status)
        assertNull(store.claimNextDue(later, maxNotFoundRetries = 3))

        // When
        store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // Then
        assertEquals(entryId, store.claimNextDue(later, maxNotFoundRetries = 3)?.entryId)
    }

    @Test
    fun testALookupPausedTooLateStillEndsAndIsRecheckedAsUsual() = runTest {
        // Given: paused while the catalog was being asked (FEAT-52)
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.controlLookup(owner, entryId, CatalogLookupAction.PAUSE)

        // When
        store.markNotFound(entryId, retryAt = later)

        // Then
        assertEquals(false, store.find(owner, entryId)?.isLookupPaused)
        assertEquals(entryId, store.claimNextDue(later, maxNotFoundRetries = 3)?.entryId)
    }

    @Test
    fun testAScanSentBackToTheCatalogIsDueAgainAtOnce() = runTest {
        // Given: one the catalog didn't have, and one linked by hand after that; neither due for an hour
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val scans = listOf(BARCODE, OTHER_BARCODE).map { store.insertPending(owner, it, addedAt, clientMutationId = null).first }
        scans.forEach { store.markNotFound(it, retryAt = later.plusSeconds(3_600)) }
        store.linkByHand(owner, scans[1], issueId = 140_000, ownedCoverName = null)

        // When: the first is scanned again, the second unlinked
        store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.unlinkByHand(owner, scans[1])

        // Then: both start over
        for (row in scans.map { db.entryRow(it) }) {
            assertEquals(0, row.attempts)
            assertTrue(row.nextAttemptAt.isBefore(later))
        }
    }

    @Test
    fun testAScanFiledInABoxBeforeItsLookupIsStillClaimed() = runTest {
        // Given
        val box = stores.containers.insert(owner, UUID.randomUUID(), "Long Box 1", ContainerKind.LONG_BOX)
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // When
        stores.containers.moveEntry(owner, entryId, UUID.fromString(box.id.value))

        // Then
        assertEquals(entryId, store.claimNextDue(later, maxNotFoundRetries = 3)?.entryId)
    }

    @Test
    fun testACopyWithoutABarcodeIsNeverQueuedForALookup() = runTest {
        // Given (FEAT-55)
        db.givenCatalogIssue(Fixtures.comicBook(id = 7))
        store.insertWithoutBarcode(owner, 7, addedAt, clientMutationId = null)

        // When / Then: the scan worker, which needs a code, never gets it
        assertNull(store.claimNextDue(later, maxNotFoundRetries = 3))
    }

    @Test
    fun testOnlyAKnownComicCanDoWithoutABarcode() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 7))
        suspend fun insert(
            issueId: Long?,
            status: String,
        ) = db.transaction {
            prepare("insert into collection_entry (id, user_id, issue_id, status) values (gen_random_uuid(), ?, ?, ?)", owner, issueId, status).update()
        }

        // When / Then: with neither, or still to be looked up, there would be no telling what it is
        assertFailsWith<SQLException> { insert(issueId = null, status = "IN_STACK") }
        assertFailsWith<SQLException> { insert(issueId = 7, status = "PENDING") }
        assertFailsWith<SQLException> { insert(issueId = 7, status = "LOOKUP_FAILED") }
        assertEquals(1, insert(issueId = 7, status = "IN_BOX"))
    }
}
