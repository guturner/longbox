package com.guturner.longbox.ui.collecting

import com.guturner.longbox.domain.session.entities.SyncState
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the library says with nothing in it: comics still syncing aren't called missing (FIX-102). */
class NothingToShowMessageTest {

    private val synced = SyncState(isServerReachable = true, pendingChanges = 0, lastSyncedAtEpochMillis = 1_000)
    private val away = synced.copy(isServerReachable = false)

    private fun firstLine(
        containerName: String? = null,
        isContainerSyncing: Boolean = false,
        totalInCollection: Int = 0,
        sync: SyncState = synced,
    ) = nothingToShowMessage(containerName, isContainerSyncing, totalInCollection, sync).lineSequence().first()

    @Test
    fun testAContainerStillSyncingSaysSo() {
        // Then
        assertEquals("Syncing the comics in Court of Owls…", firstLine("Court of Owls", isContainerSyncing = true))
        assertEquals("The comics in Court of Owls haven't synced to this device yet.", firstLine("Court of Owls", isContainerSyncing = true, sync = away))
    }

    @Test
    fun testAnEmptyContainerAsksForAScan() {
        // Then
        assertEquals("No comics in Court of Owls yet.", firstLine("Court of Owls"))
    }

    @Test
    fun testTheWholeLibraryIsOnlyEmptyOnceItHasSynced() {
        // Then
        assertEquals("Syncing your comics…", firstLine(sync = synced.copy(lastSyncedAtEpochMillis = null)))
        assertEquals("Your longbox is empty.", firstLine())
        assertEquals("Your longbox is empty.", firstLine(sync = away.copy(lastSyncedAtEpochMillis = null)))
        assertEquals("No comics match these filters.", firstLine(totalInCollection = 12))
    }
}
