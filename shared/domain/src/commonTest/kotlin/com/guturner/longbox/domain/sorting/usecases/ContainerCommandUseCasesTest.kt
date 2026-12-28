package com.guturner.longbox.domain.sorting.usecases

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.Container
import com.guturner.longbox.testing.FakeContainerRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The changes the apps make to their containers, each through its own use case. */
class ContainerCommandUseCasesTest {

    private val divider = ComicBookDivider(ComicBookDividerId("d1"), "", ComicBookDividerColor.BLACK, 0)
    private val box = Container(ContainerId("box"), "Box", ContainerKind.SHORT_BOX, entryCount = 0, createdAtEpochMillis = 0, dividers = listOf(divider))
    private val repository = FakeContainerRepository(initial = listOf(box))

    @Test
    fun testANameTooLongIsRefusedOnTheDevice() = runTest {
        // Given
        val invalid = Result.Failure(ApplicationError.InvalidInput("Names can be up to 100 characters."))

        // Then: refused before it's sent, the same as the server would
        assertEquals(invalid, CreateContainerUseCase(repository)("a".repeat(101), ContainerKind.SHORT_BOX))
        assertEquals(invalid, RenameContainerUseCase(repository)(box.id, "a".repeat(101)))
        assertEquals(listOf(box), repository.containers.value)
    }

    @Test
    fun testDividersAreMovedAndTakenOut() = runTest {
        // When
        val moved = MoveComicBookDividerUseCase(repository)(box.id, divider.id, position = -3)
        val removed = RemoveComicBookDividerUseCase(repository)(box.id, divider.id)

        // Then: a place before the front is the front
        assertEquals(0, (moved as Result.Success).value.dividers.single().position)
        assertTrue((removed as Result.Success).value.dividers.isEmpty())
    }
}
