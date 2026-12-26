package com.guturner.longbox.server.collecting.persistence

import com.guturner.longbox.domain.collecting.constants.CatalogLookupAction
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.server.Fixtures
import com.guturner.longbox.server.TestDatabase
import com.guturner.longbox.server.cachedBarcodes
import com.guturner.longbox.server.collecting.ports.BarcodeLink
import com.guturner.longbox.server.collecting.ports.QueuedScan
import com.guturner.longbox.server.common.Database
import com.guturner.longbox.server.entryRow
import com.guturner.longbox.server.givenCachedBarcode
import com.guturner.longbox.server.givenCatalogIssue
import com.guturner.longbox.server.givenUser
import com.guturner.longbox.server.rowCount
import com.guturner.longbox.server.sorting.persistence.JdbcContainerStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [JdbcCollectionStore] against a real, migrated Postgres. Skipped when Docker isn't running. */
class JdbcCollectionStoreTest {

    private lateinit var db: Database
    private lateinit var store: JdbcCollectionStore
    private lateinit var containers: JdbcContainerStore
    private lateinit var owner: UUID
    private lateinit var stranger: UUID

    private val addedAt = Instant.parse("2026-12-04T12:00:00Z")

    /**
     * Comfortably after the database's now(), which insertPending uses for next_attempt_at.
     * Millisecond precision, so it survives Postgres's microsecond timestamps unchanged.
     */
    private val later get() = Instant.now().truncatedTo(ChronoUnit.MILLIS).plusSeconds(60)

    @BeforeTest
    fun setUp() {
        db = TestDatabase.clean()
        store = JdbcCollectionStore(db)
        containers = JdbcContainerStore(db)
        runBlocking {
            owner = db.givenUser("guy@example.com")
            stranger = db.givenUser("stranger@example.com")
        }
    }

    @Test
    fun testInsertPendingCreatesAPendingEntry() = runTest {
        // When
        val (entryId, isCopy) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // Then
        assertFalse(isCopy)
        val entry = assertNotNull(store.find(owner, entryId))
        assertEquals(BARCODE, entry.scannedBarcode)
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, entry.state)
        assertEquals(addedAt.toEpochMilli(), entry.addedAtEpochMillis)
        assertEquals(1, entry.copyCount)
        assertNull(entry.comicBook)
        assertNull(entry.containerId)
    }

    @Test
    fun testInsertPendingKeepsAPeriodicalCode() = runTest {
        // When: a 1970s-80s newsstand scan, 12 digits and the 2-digit month (FIX-101)
        val (entryId, _) = store.insertPending(owner, PERIODICAL_BARCODE, addedAt, clientMutationId = null)

        // Then: the database takes 14 digits, as it takes 12 and 17
        assertEquals(PERIODICAL_BARCODE, assertNotNull(store.find(owner, entryId)).scannedBarcode)
    }

    @Test
    fun testInsertPendingWithoutMergingAddsANewEntryForTheSameCode() = runTest {
        // Given: a newsstand code's February Conan, which may be another year's than the next one (FIX-101)
        val (first, _) = store.insertPending(owner, PERIODICAL_BARCODE, addedAt, clientMutationId = null, mergeSameCode = false)

        // When
        val (second, isCopy) = store.insertPending(owner, PERIODICAL_BARCODE, addedAt, clientMutationId = null, mergeSameCode = false)

        // Then: two entries of one copy each
        assertFalse(isCopy)
        assertTrue(first != second)
        assertEquals(listOf(1, 1), listOf(first, second).map { store.find(owner, it)!!.copyCount })
    }

    @Test
    fun testLinkByHandForOneCopyLeavesTheOthersAndKeepsNoLink() = runTest {
        // Given: two copies with one newsstand code, both unmatched (FIX-101)
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val (mine, _) = store.insertPending(owner, PERIODICAL_BARCODE, addedAt, clientMutationId = null, mergeSameCode = false)
        val (other, _) = store.insertPending(owner, PERIODICAL_BARCODE, addedAt, clientMutationId = null, mergeSameCode = false)
        store.markNotFound(mine, retryAt = later)
        store.markNotFound(other, retryAt = later)

        // When
        val filed = store.linkByHand(owner, mine, issueId = 140_000, ownedCoverName = null, everyCopy = false)

        // Then
        assertEquals(listOf(mine), filed)
        assertTrue(store.find(owner, mine)!!.isLinkedByHand)
        assertNull(store.find(owner, other)!!.comicBook)
        assertNull(store.barcodeLink(owner, PERIODICAL_BARCODE))
    }

    @Test
    fun testUnlinkByHandForOneCopyRequeuesOnlyIt() = runTest {
        // Given: two copies with one newsstand code, each linked by hand (FIX-101)
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val (mine, _) = store.insertPending(owner, PERIODICAL_BARCODE, addedAt, clientMutationId = null, mergeSameCode = false)
        val (other, _) = store.insertPending(owner, PERIODICAL_BARCODE, addedAt, clientMutationId = null, mergeSameCode = false)
        store.linkByHand(owner, mine, issueId = 140_000, ownedCoverName = null, everyCopy = false)
        store.linkByHand(owner, other, issueId = 140_000, ownedCoverName = null, everyCopy = false)

        // When
        val requeued = store.unlinkByHand(owner, mine, everyCopy = false)

        // Then
        assertEquals(listOf(mine), requeued)
        assertTrue(store.find(owner, other)!!.isLinkedByHand)
    }

    @Test
    fun testLinkByHandKeepsAPeriodicalCode() = runTest {
        // Given: a newsstand scan Metron has no UPC for, as with every Conan the Barbarian (1970) issue (FIX-101)
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val (entryId, _) = store.insertPending(owner, PERIODICAL_BARCODE, addedAt, clientMutationId = null)
        store.markNotFound(entryId, retryAt = later)

        // When
        store.linkByHand(owner, entryId, issueId = 140_000, ownedCoverName = null)

        // Then
        assertEquals(BarcodeLink(140_000, null), store.barcodeLink(owner, PERIODICAL_BARCODE))
    }

    @Test
    fun testInsertPendingReplayedMutationReturnsTheOriginalEntry() = runTest {
        // Given
        val (first, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = "m-1")

        // When
        val (replayed, isCopy) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = "m-1")

        // Then
        assertEquals(first, replayed)
        assertFalse(isCopy)
        assertEquals(1, store.list(owner).single().copyCount)
    }

    @Test
    fun testInsertPendingSameMutationIdFromAnotherUserIsSeparate() = runTest {
        // Given
        val (mine, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = "m-1")

        // When
        val (theirs, _) = store.insertPending(stranger, BARCODE, addedAt, clientMutationId = "m-1")

        // Then
        assertTrue(mine != theirs)
        assertEquals(1, store.list(owner).size)
        assertEquals(1, store.list(stranger).size)
    }

    @Test
    fun testInsertPendingSameBarcodeAddsACopy() = runTest {
        // Given
        val (first, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = "m-1")

        // When
        val (second, isCopy) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = "m-2")

        // Then
        assertEquals(first, second)
        assertTrue(isCopy)
        assertEquals(2, store.find(owner, first)!!.copyCount)
    }

    @Test
    fun testInsertPendingRescanOfFailedLookupRetriesIt() = runTest {
        // Given
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.markNotFound(entryId, retryAt = later.plusSeconds(3_600))

        // When
        val (rescanned, isCopy) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // Then
        assertEquals(entryId, rescanned)
        assertFalse(isCopy)
        val row = db.entryRow(entryId)
        assertEquals("PENDING", row.status)
        assertEquals(0, row.attempts)
        assertTrue(row.nextAttemptAt.isBefore(later), "due again straight away")
        assertEquals(1, store.find(owner, entryId)!!.copyCount)
    }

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
    fun testListReturnsOnlyTheOwnersEntriesInScanOrder() = runTest {
        // Given
        val (first, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        val (second, _) = store.insertPending(owner, OTHER_BARCODE, addedAt.plusSeconds(1), clientMutationId = null)
        store.insertPending(stranger, BARCODE, addedAt, clientMutationId = null)

        // When
        val entries = store.list(owner)

        // Then
        assertEquals(listOf(first.toString(), second.toString()), entries.map { it.id.value })
    }

    @Test
    fun testFindAnotherUsersEntryReturnsNull() = runTest {
        // Given
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // When
        val found = store.find(stranger, entryId)

        // Then
        assertNull(found)
    }

    @Test
    fun testDeleteRemovesOnlyTheOwnersEntry() = runTest {
        // Given
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // When
        val deletedByStranger = store.delete(stranger, entryId)
        val deletedByOwner = store.delete(owner, entryId)

        // Then
        assertFalse(deletedByStranger)
        assertTrue(deletedByOwner)
        assertEquals(0, db.rowCount("collection_entry"))
    }

    @Test
    fun testCountTodayCountsTheUsersScansSinceTheCutoff() = runTest {
        // Given
        store.insertPending(owner, BARCODE, addedAt.minusSeconds(60), clientMutationId = null)
        store.insertPending(owner, OTHER_BARCODE, addedAt, clientMutationId = null)
        store.insertPending(stranger, OTHER_BARCODE, addedAt, clientMutationId = null)

        // When
        val count = store.countToday(owner, since = addedAt)

        // Then
        assertEquals(1, count)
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
    fun testMarkResolvedUnsortedEntryGoesToTheStack() = runTest {
        // Given
        val comic = Fixtures.comicBook(id = 140_000)
        db.givenCatalogIssue(comic)
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // When
        store.markResolved(entryId, issueId = 140_000, ownedCoverName = "Cover B")

        // Then
        val entry = store.find(owner, entryId)!!
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, entry.state)
        assertEquals(ComicBookId(140_000), entry.comicBook?.id)
        assertEquals("Batman (2024) #1", entry.comicBook?.displayTitle)
        assertEquals("Cover B", entry.ownedCoverName)
        assertEquals(1, db.entryRow(entryId).attempts)
    }

    @Test
    fun testMarkResolvedScanFiledIntoABoxEndsUpInTheBox() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val box = containers.insert(owner, UUID.randomUUID(), "Long Box 1", ContainerKind.LONG_BOX)
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        containers.moveEntry(owner, entryId, UUID.fromString(box.id.value))

        // When
        store.markResolved(entryId, issueId = 140_000, ownedCoverName = null)

        // Then
        val entry = store.find(owner, entryId)!!
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_BOX, entry.state)
        assertEquals(box.id, entry.containerId)
        assertEquals("Long Box 1", entry.containerName)
    }

    @Test
    fun testMarkResolvedScanFiledIntoAStackStaysInTheStack() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val stack = containers.insert(owner, UUID.randomUUID(), "To Read", ContainerKind.STACK)
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        containers.moveEntry(owner, entryId, UUID.fromString(stack.id.value))

        // When
        store.markResolved(entryId, issueId = 140_000, ownedCoverName = null)

        // Then
        val entry = store.find(owner, entryId)!!
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, entry.state)
        assertEquals(ContainerId(stack.id.value), entry.containerId)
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

    @Test
    fun testCollectedComicBooksAreEveryonesOnceEach() = runTest {
        // Given: both users own issue 140000, the owner owns 140001, and a scan is still pending
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_001))
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_002))
        val (mine, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        val (theirs, _) = store.insertPending(stranger, BARCODE, addedAt, clientMutationId = null)
        val (another, _) = store.insertPending(owner, OTHER_BARCODE, addedAt, clientMutationId = null)
        store.insertPending(owner, "761941385497", addedAt, clientMutationId = null)
        store.markResolved(mine, issueId = 140_000, ownedCoverName = null)
        store.markResolved(theirs, issueId = 140_000, ownedCoverName = null)
        store.markResolved(another, issueId = 140_001, ownedCoverName = null)

        // When
        val collected = store.collectedComicBooks()

        // Then: 140002 is only cached, in no one's collection
        assertEquals(listOf(ComicBookId(140_000), ComicBookId(140_001)), collected.map { it.id })
    }

    @Test
    fun testMarkResolvedLinkedByHandMarksTheEntry() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // When
        store.markResolved(entryId, issueId = 140_000, ownedCoverName = null, linkedByHand = true)

        // Then
        assertTrue(store.find(owner, entryId)!!.isLinkedByHand)
    }

    @Test
    fun testLinkByHandFilesTheFailedScanAndKeepsItsBarcode() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.markNotFound(entryId, retryAt = later)

        // When
        val filed = store.linkByHand(owner, entryId, issueId = 140_000, ownedCoverName = "Cover B")

        // Then
        assertEquals(listOf(entryId), filed)
        val entry = store.find(owner, entryId)!!
        assertEquals(ComicBookCollectionEntryLifecycleState.IN_STACK, entry.state)
        assertEquals(ComicBookId(140_000), entry.comicBook?.id)
        assertEquals(BARCODE, entry.scannedBarcode, "the barcode stays as scanned")
        assertEquals("Cover B", entry.ownedCoverName)
        assertTrue(entry.isLinkedByHand)
        assertEquals(BarcodeLink(140_000, "Cover B"), store.barcodeLink(owner, BARCODE))
    }

    @Test
    fun testLinkByHandIsPerAccount() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val (mine, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        val (theirs, _) = store.insertPending(stranger, BARCODE, addedAt, clientMutationId = null)

        // When
        store.linkByHand(owner, mine, issueId = 140_000, ownedCoverName = null)

        // Then
        assertNull(store.barcodeLink(stranger, BARCODE))
        assertNull(store.find(stranger, theirs)!!.comicBook)
        assertFalse(store.find(stranger, theirs)!!.isLinkedByHand)
    }

    @Test
    fun testLinkByHandAnotherUsersEntryReturnsNull() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)

        // When
        val filed = store.linkByHand(stranger, entryId, issueId = 140_000, ownedCoverName = null)

        // Then
        assertNull(filed)
        assertNull(store.barcodeLink(stranger, BARCODE))
        assertNull(store.barcodeLink(owner, BARCODE))
    }

    @Test
    fun testLinkByHandLeavesCopiesTheCatalogMatchedAlone() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_001))
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.markResolved(entryId, issueId = 140_000, ownedCoverName = null)

        // When
        val filed = store.linkByHand(owner, entryId, issueId = 140_001, ownedCoverName = null)

        // Then
        assertEquals(emptyList(), filed)
        val entry = store.find(owner, entryId)!!
        assertEquals(ComicBookId(140_000), entry.comicBook?.id)
        assertFalse(entry.isLinkedByHand)
    }

    @Test
    fun testLinkByHandAgainMovesTheLink() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_001))
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.linkByHand(owner, entryId, issueId = 140_000, ownedCoverName = null)

        // When
        val filed = store.linkByHand(owner, entryId, issueId = 140_001, ownedCoverName = "Cover C")

        // Then
        assertEquals(listOf(entryId), filed)
        assertEquals(ComicBookId(140_001), store.find(owner, entryId)!!.comicBook?.id)
        assertEquals(BarcodeLink(140_001, "Cover C"), store.barcodeLink(owner, BARCODE))
    }

    @Test
    fun testUnlinkByHandSendsTheScanBackToTheCatalog() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.markNotFound(entryId, retryAt = later.plusSeconds(3_600))
        store.linkByHand(owner, entryId, issueId = 140_000, ownedCoverName = "Cover B")

        // When
        val unlinked = store.unlinkByHand(owner, entryId)

        // Then
        assertEquals(listOf(entryId), unlinked)
        assertNull(store.barcodeLink(owner, BARCODE))
        val entry = store.find(owner, entryId)!!
        assertEquals(ComicBookCollectionEntryLifecycleState.PENDING, entry.state)
        assertNull(entry.comicBook)
        assertNull(entry.ownedCoverName)
        assertFalse(entry.isLinkedByHand)
        val row = db.entryRow(entryId)
        assertEquals(0, row.attempts)
        assertTrue(row.nextAttemptAt.isBefore(later), "due again straight away")
    }

    @Test
    fun testUnlinkByHandAnotherUsersEntryReturnsNull() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 140_000))
        val (entryId, _) = store.insertPending(owner, BARCODE, addedAt, clientMutationId = null)
        store.linkByHand(owner, entryId, issueId = 140_000, ownedCoverName = null)

        // When
        val unlinked = store.unlinkByHand(stranger, entryId)

        // Then
        assertNull(unlinked)
        assertNotNull(store.barcodeLink(owner, BARCODE))
        assertTrue(store.find(owner, entryId)!!.isLinkedByHand)
    }

    @Test
    fun testClaimNextDueCarriesTheScansOwner() = runTest {
        // Given
        store.insertPending(stranger, BARCODE, addedAt, clientMutationId = null)

        // When
        val claimed = store.claimNextDue(later, maxNotFoundRetries = 3)

        // Then
        assertEquals(stranger, claimed?.userId)
    }

    /** A copy of [issueId] in [userId]'s collection, matched by the catalog. */
    private suspend fun givenCopy(
        userId: UUID,
        issueId: Long,
        code: String = BARCODE,
    ): UUID {
        val (entryId, _) = store.insertPending(userId, code, addedAt, clientMutationId = null)
        store.markResolved(entryId, issueId, ownedCoverName = null)
        return entryId
    }

    @Test
    fun testAnAliasComesWithEveryCopyOfItsIssue() = runTest {
        // Given: two copies of issue 7, one of issue 8 (FEAT-48)
        db.givenCatalogIssue(Fixtures.comicBook(id = 7))
        db.givenCatalogIssue(Fixtures.comicBook(id = 8))
        val first = givenCopy(owner, 7, BARCODE)
        val second = givenCopy(owner, 7, OTHER_BARCODE)
        val other = givenCopy(owner, 8, "761941385497")

        // When
        store.saveAlias(owner, 7, ComicBookAlias("Detective", "0.5"))

        // Then: listed, found and moved copies all carry it; the other issue doesn't
        val byId = store.list(owner).associateBy { UUID.fromString(it.id.value) }
        assertEquals(ComicBookAlias("Detective", "0.5"), byId.getValue(first).alias)
        assertEquals(ComicBookAlias("Detective", "0.5"), byId.getValue(second).alias)
        assertEquals(ComicBookAlias.NONE, byId.getValue(other).alias)
        assertEquals(ComicBookAlias("Detective", "0.5"), store.find(owner, first)?.alias)
        assertEquals(setOf(first, second), store.copiesOf(owner, 7).map { UUID.fromString(it.id.value) }.toSet())
    }

    @Test
    fun testSavingAnAliasAgainReplacesIt() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 7))
        val copy = givenCopy(owner, 7)
        store.saveAlias(owner, 7, ComicBookAlias("Detective", "0.5"))

        // When
        store.saveAlias(owner, 7, ComicBookAlias(issueNumber = "0"))

        // Then
        assertEquals(ComicBookAlias(issueNumber = "0"), store.find(owner, copy)?.alias)
    }

    @Test
    fun testAnEmptyAliasTakesItOff() = runTest {
        // Given
        db.givenCatalogIssue(Fixtures.comicBook(id = 7))
        val copy = givenCopy(owner, 7)
        store.saveAlias(owner, 7, ComicBookAlias("Detective"))

        // When
        store.saveAlias(owner, 7, ComicBookAlias.NONE)

        // Then
        assertEquals(ComicBookAlias.NONE, store.find(owner, copy)?.alias)
        assertEquals(0, db.rowCount("comic_book_alias"))
    }

    @Test
    fun testAnAliasIsTheAccountsOwn() = runTest {
        // Given: both have issue 7; only the owner gives it an alias
        db.givenCatalogIssue(Fixtures.comicBook(id = 7))
        givenCopy(owner, 7)
        val strangersCopy = givenCopy(stranger, 7)

        // When
        store.saveAlias(owner, 7, ComicBookAlias("Detective"))

        // Then
        assertEquals(ComicBookAlias.NONE, store.find(stranger, strangersCopy)?.alias)
        assertTrue(store.copiesOf(owner, 8).isEmpty())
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
}
