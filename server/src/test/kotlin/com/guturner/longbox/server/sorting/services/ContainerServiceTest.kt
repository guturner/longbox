package com.guturner.longbox.server.sorting.services

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.server.sorting.events.ContainerEvent
import com.guturner.longbox.server.collecting.events.ComicBookCollectionEntryEvent
import com.guturner.longbox.server.sorting.events.RecordingContainerEventPublisher
import com.guturner.longbox.server.collecting.events.RecordingEventPublisher
import com.guturner.longbox.server.sorting.persistence.ContainerStore
import kotlinx.coroutines.test.runTest
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ContainerServiceTest {

    private val userId = UUID.randomUUID()

    private class FakeContainerStore : ContainerStore {
        val containers = mutableMapOf<UUID, Container>()
        val comicBookCollectionEntries = mutableMapOf<UUID, ComicBookCollectionEntry>()

        override suspend fun list(userId: UUID): List<Container> = containers.values.toList()

        override suspend fun find(userId: UUID, containerId: UUID): Container? = containers[containerId]

        override suspend fun insert(userId: UUID, containerId: UUID, name: String, kind: ContainerKind): Container {
            val c = Container(ContainerId(containerId.toString()), name, kind, 0, Instant.now().toEpochMilli())
            containers[containerId] = c
            return c
        }

        override suspend fun rename(userId: UUID, containerId: UUID, newName: String): Container? {
            val existing = containers[containerId] ?: return null
            val updated = existing.copy(name = newName)
            containers[containerId] = updated
            return updated
        }

        override suspend fun delete(userId: UUID, containerId: UUID): Boolean =
            containers.remove(containerId) != null

        override suspend fun moveEntry(userId: UUID, entryId: UUID, containerId: UUID): ComicBookCollectionEntry? {
            val container = containers[containerId] ?: return null
            val entry = comicBookCollectionEntries[entryId] ?: ComicBookCollectionEntry(
                ComicBookCollectionEntryId(entryId.toString()), "code", ComicBookCollectionEntryLifecycleState.IN_STACK, null, null,
                Instant.now().toEpochMilli(),
            )
            val newState = if (container.kind != ContainerKind.STACK) ComicBookCollectionEntryLifecycleState.IN_BOX else ComicBookCollectionEntryLifecycleState.IN_STACK
            val updated = entry.copy(
                state = newState,
                containerId = ContainerId(containerId.toString()),
                containerName = container.name,
            )
            comicBookCollectionEntries[entryId] = updated
            return updated
        }

        override suspend fun reorderEntries(userId: UUID, containerId: UUID?, entryIds: List<UUID>) {}

        override suspend fun reorder(userId: UUID, containerIds: List<UUID>) {
            containerIds.forEachIndexed { index, id ->
                containers[id] = containers[id]?.copy(sortOrder = index + 1) ?: return
            }
        }

        override suspend fun updateLabel(userId: UUID, containerId: UUID, label: ContainerLabel?): Container? {
            val existing = containers[containerId] ?: return null
            val updated = existing.copy(label = label)
            containers[containerId] = updated
            return updated
        }

        override suspend fun removeFromContainer(userId: UUID, entryId: UUID): ComicBookCollectionEntry? {
            val entry = comicBookCollectionEntries[entryId] ?: ComicBookCollectionEntry(
                ComicBookCollectionEntryId(entryId.toString()), "code", ComicBookCollectionEntryLifecycleState.IN_STACK, null, null,
                Instant.now().toEpochMilli(),
            )
            val updated = entry.copy(state = ComicBookCollectionEntryLifecycleState.IN_STACK, containerId = null, containerName = null)
            comicBookCollectionEntries[entryId] = updated
            return updated
        }
    }

    private fun buildService(
        store: FakeContainerStore,
        entryEvents: RecordingEventPublisher,
        containerEvents: RecordingContainerEventPublisher,
    ) = ContainerService(store, entryEvents, containerEvents)

    @Test
    fun testCreateContainerPublishesCreatedEvent() = runTest {
        val store = FakeContainerStore()
        val entryEvents = RecordingEventPublisher()
        val containerEvents = RecordingContainerEventPublisher()
        val service = buildService(store, entryEvents, containerEvents)

        val result = service.create(userId, "My Stack", ContainerKind.STACK)

        assertIs<Result.Success<*>>(result)
        assertEquals(1, containerEvents.recorded.size)
        val event = assertIs<ContainerEvent.Created>(containerEvents.recorded[0])
        assertEquals("My Stack", event.name)
        assertEquals("STACK", event.kind)
    }

    @Test
    fun testRenameContainerPublishesRenamedEvent() = runTest {
        val store = FakeContainerStore()
        val entryEvents = RecordingEventPublisher()
        val containerEvents = RecordingContainerEventPublisher()
        val service = buildService(store, entryEvents, containerEvents)

        val created = service.create(userId, "Old Name", ContainerKind.SHORT_BOX)
        assertIs<Result.Success<*>>(created)
        containerEvents.recorded.clear()

        val containerId = (created as Result.Success).value.id.value
        val result = service.rename(userId, containerId, "New Name")

        assertIs<Result.Success<*>>(result)
        assertEquals(1, containerEvents.recorded.size)
        val event = assertIs<ContainerEvent.Renamed>(containerEvents.recorded[0])
        assertEquals("Old Name", event.oldName)
        assertEquals("New Name", event.newName)
    }

    @Test
    fun testDeleteContainerPublishesDeletedEvent() = runTest {
        val store = FakeContainerStore()
        val entryEvents = RecordingEventPublisher()
        val containerEvents = RecordingContainerEventPublisher()
        val service = buildService(store, entryEvents, containerEvents)

        val created = service.create(userId, "To Delete", ContainerKind.STACK)
        assertIs<Result.Success<*>>(created)
        containerEvents.recorded.clear()

        val containerId = (created as Result.Success).value.id.value
        val result = service.delete(userId, containerId)

        assertIs<Result.Success<*>>(result)
        assertEquals(1, containerEvents.recorded.size)
        assertIs<ContainerEvent.Deleted>(containerEvents.recorded[0])
    }

    @Test
    fun testMoveEntryPublishesMovedToContainerEvent() = runTest {
        val store = FakeContainerStore()
        val entryEvents = RecordingEventPublisher()
        val containerEvents = RecordingContainerEventPublisher()
        val service = buildService(store, entryEvents, containerEvents)

        val created = service.create(userId, "Physical Box", ContainerKind.LONG_BOX)
        assertIs<Result.Success<*>>(created)
        val containerId = (created as Result.Success).value.id.value

        val entryId = UUID.randomUUID().toString()
        val result = service.moveComicBookCollectionEntry(userId, entryId, containerId)

        assertIs<Result.Success<*>>(result)
        assertEquals(1, entryEvents.recorded.size)
        val event = assertIs<ComicBookCollectionEntryEvent.MovedToContainer>(entryEvents.recorded[0])
        assertEquals(UUID.fromString(containerId), event.containerId)
    }

    @Test
    fun testRemoveFromContainerPublishesRemovedFromContainerEvent() = runTest {
        val store = FakeContainerStore()
        val entryEvents = RecordingEventPublisher()
        val containerEvents = RecordingContainerEventPublisher()
        val service = buildService(store, entryEvents, containerEvents)

        val entryId = UUID.randomUUID().toString()
        val result = service.removeComicBookCollectionEntryFromContainer(userId, entryId)

        assertIs<Result.Success<*>>(result)
        assertEquals(1, entryEvents.recorded.size)
        assertIs<ComicBookCollectionEntryEvent.RemovedFromContainer>(entryEvents.recorded[0])
    }
}
