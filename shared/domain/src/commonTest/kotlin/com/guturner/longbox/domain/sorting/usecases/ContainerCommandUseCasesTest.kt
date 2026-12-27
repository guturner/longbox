package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.FakeContainerRepository
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.labeling.entities.ContainerLabel
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.domain.sorting.repositories.ContainerRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The changes the apps make to their containers, each through its own use case. */
class ContainerCommandUseCasesTest {

    private val boxId = ContainerId("box")
    private val box = Container(boxId, "Box", ContainerKind.SHORT_BOX, entryCount = 0, createdAtEpochMillis = 0)
    private val entryId = ComicBookCollectionEntryId("e1")
    private val entry = ComicBookCollectionEntry(entryId, "75960609558200111", ComicBookCollectionEntryLifecycleState.IN_STACK, null, null, 0)
    private val calls = mutableListOf<String>()

    private val fake =
        FakeContainerRepository(listOf(box.copy(dividers = listOf(ComicBookDivider(ComicBookDividerId("d1"), "", ComicBookDividerColor.BLACK, 0)))))
    private val repository = object : ContainerRepository by fake {
        override suspend fun createContainer(
            name: String,
            kind: ContainerKind,
            clientMutationId: String?,
        ): Result<Container> {
            calls += "create $name $kind"
            return Result.Success(box.copy(name = name, kind = kind))
        }

        override suspend fun renameContainer(
            id: ContainerId,
            newName: String,
        ): Result<Container> {
            calls += "rename ${id.value} $newName"
            return Result.Success(box.copy(name = newName))
        }

        override suspend fun deleteContainer(id: ContainerId): Result<Unit> {
            calls += "delete ${id.value}"
            return Result.Success(Unit)
        }

        override suspend fun updateContainerLabel(
            id: ContainerId,
            label: ContainerLabel?,
        ): Result<Container> {
            calls += "label ${id.value} ${label?.logo}"
            return Result.Success(box.copy(label = label))
        }

        override suspend fun updateContainerSlotMap(map: List<String?>) {
            calls += "arrange $map"
        }

        override suspend fun updateContainerEntrySort(
            id: ContainerId,
            sort: ComicBookCollectionSortSpec,
        ): Result<Container> {
            calls += "sort ${id.value} ${sort.levels.map { it.field }}"
            return Result.Success(box.copy(entrySort = sort))
        }

        override suspend fun updateLibrarySort(sort: ComicBookCollectionSortSpec): Result<Unit> {
            calls += "sort library ${sort.levels.map { it.field }}"
            return Result.Success(Unit)
        }

        override suspend fun moveComicBookCollectionEntryToContainer(
            comicBookCollectionEntryId: ComicBookCollectionEntryId,
            containerId: ContainerId,
        ): Result<ComicBookCollectionEntry> {
            calls += "move ${comicBookCollectionEntryId.value} ${containerId.value}"
            return Result.Success(entry.copy(containerId = containerId))
        }

        override suspend fun removeComicBookCollectionEntryFromContainer(
            comicBookCollectionEntryId: ComicBookCollectionEntryId,
        ): Result<ComicBookCollectionEntry> {
            calls += "take out ${comicBookCollectionEntryId.value}"
            return Result.Success(entry)
        }
    }

    @Test
    fun testANameTooLongIsRefusedOnTheDevice() = runTest {
        // Given
        val invalid = Result.Failure(ApplicationError.InvalidInput("Names can be up to 100 characters."))

        // Then: refused before it's sent, the same as the server would
        assertEquals(invalid, CreateContainerUseCase(repository)("a".repeat(101), ContainerKind.SHORT_BOX))
        assertEquals(invalid, RenameContainerUseCase(repository)(boxId, "a".repeat(101)))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun testDividersAreMovedAndTakenOut() = runTest {
        // When
        val moved = MoveComicBookDividerUseCase(repository)(boxId, ComicBookDividerId("d1"), position = -3)
        val removed = RemoveComicBookDividerUseCase(repository)(boxId, ComicBookDividerId("d1"))

        // Then: a place before the front is the front
        assertEquals(0, (moved as Result.Success).value.dividers.single().position)
        assertTrue((removed as Result.Success).value.dividers.isEmpty())
    }
}
