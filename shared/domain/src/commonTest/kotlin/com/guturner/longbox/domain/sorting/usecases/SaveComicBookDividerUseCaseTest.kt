package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.testing.FakeComicBookCollectionRepository
import com.guturner.longbox.testing.FakeContainerRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** FEAT-47: dividers go in boxes with room, with a short title or none. */
class SaveComicBookDividerUseCaseTest {

    private val boxId = ContainerId("box")
    private val collection = FakeComicBookCollectionRepository()
    private val containers = FakeContainerRepository(collection, listOf(Container(boxId, "Event Box", ContainerKind.SHORT_BOX, 0, createdAtEpochMillis = 0)))
    private val save = SaveComicBookDividerUseCase(containers, CheckContainerRoomUseCase(collection, containers))

    private val dividers get() = containers.containers.value.single().dividers

    private fun comicsInBox(count: Int) = (0 until count).map {
        val id = ComicBookCollectionEntryId("e$it")
        ComicBookCollectionEntry(id, "000000000000", ComicBookCollectionEntryLifecycleState.IN_BOX, null, null, 0, containerId = boxId)
    }

    private fun invalid(message: String) = Result.Failure(ApplicationError.InvalidInput(message))

    @Test
    fun testAddsADividerTrimmedWhereAsked() = runTest {
        // Given
        collection.entries.value = comicsInBox(8)

        // When
        val result = save(boxId, ComicBookDividerDraft("  1.1 Owls ", ComicBookDividerColor.PINK), position = 4)

        // Then
        assertIs<Result.Success<Container>>(result)
        assertEquals(listOf(Triple("1.1 Owls", ComicBookDividerColor.PINK, 4)), dividers.map { Triple(it.title, it.color, it.position) })
    }

    @Test
    fun testATitleTooLongIsRefused() = runTest {
        // Then
        assertEquals(invalid("Divider titles are up to 12 characters."), save(boxId, ComicBookDividerDraft("1.1 - Court of Owls")))
        assertTrue(dividers.isEmpty())
    }

    @Test
    fun testAFullBoxRefusesADivider() = runTest {
        // Given: 149 comics and a divider fill a 150-comic box
        collection.entries.value = comicsInBox(149)
        val divider = ComicBookDivider(ComicBookDividerId("d"), "", ComicBookDividerColor.BLACK, 0)
        containers.containers.value = containers.containers.value.map { it.copy(dividers = listOf(divider)) }

        // When / Then
        assertEquals(invalid("Event Box is full, so there's no room for a divider."), save(boxId, ComicBookDividerDraft()))
        assertEquals(listOf(divider), dividers)
    }

    @Test
    fun testStacksHaveNoDividers() = runTest {
        // Given
        containers.containers.value = containers.containers.value.map { it.copy(kind = ContainerKind.STACK) }

        // When / Then
        assertEquals(invalid("Dividers go in boxes, not stacks."), save(boxId, ComicBookDividerDraft()))
    }

    @Test
    fun testAPositionBeforeTheFrontGoesAtTheFront() = runTest {
        // When
        save(boxId, ComicBookDividerDraft(), position = -1)

        // Then
        assertEquals(0, dividers.single().position)
    }

    @Test
    fun testChangesToADividerAreSavedEvenInAFullBox() = runTest {
        // Given: a full box, whose divider is renamed
        val divider = ComicBookDivider(ComicBookDividerId("d"), "OLD", ComicBookDividerColor.BLACK, 0)
        collection.entries.value = comicsInBox(149)
        containers.containers.value = containers.containers.value.map { it.copy(dividers = listOf(divider)) }

        // When
        val result = save(boxId, ComicBookDividerDraft(" NEW ", ComicBookDividerColor.GREEN), dividerId = divider.id)

        // Then
        assertIs<Result.Success<Container>>(result)
        assertEquals(listOf(divider.copy(title = "NEW", color = ComicBookDividerColor.GREEN)), dividers)
    }
}
