package com.guturner.longbox.server.collecting.services

import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

/** FEAT-47: renaming boxes and fitting their dividers both follow the comics in a container. */
class ContainerContentsListenersTest {

    private val userId = UUID.randomUUID()
    private val entryId = UUID.randomUUID()
    private val containerId = UUID.randomUUID()

    /** Records what it's told; knows the container only if [knows]. */
    private class Recording(private val knows: UUID?) : ContainerContentsListener {
        val told = mutableListOf<String>()

        override suspend fun containerOf(
            userId: UUID,
            entryId: UUID,
        ): UUID? = knows

        override suspend fun contentsChanged(
            userId: UUID,
            containerId: UUID?,
        ) {
            told += "contents $containerId"
        }

        override suspend fun entryChanged(entryId: UUID) {
            told += "entry $entryId"
        }
    }

    @Test
    fun testEachIsToldInTurn() = runTest {
        // Given
        val first = Recording(knows = null)
        val second = Recording(knows = containerId)
        val both = ContainerContentsListeners(listOf(first, second))

        // When
        val found = both.containerOf(userId, entryId)
        both.contentsChanged(userId, containerId)
        both.entryChanged(entryId)

        // Then: the first answer any gives
        assertEquals(containerId, found)
        assertEquals(listOf("contents $containerId", "entry $entryId"), first.told)
        assertEquals(first.told, second.told)
    }
}
