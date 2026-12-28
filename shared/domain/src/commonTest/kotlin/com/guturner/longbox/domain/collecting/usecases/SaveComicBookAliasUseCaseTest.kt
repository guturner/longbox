package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.Fixtures.batmanComicBookSeries
import com.guturner.longbox.domain.Fixtures.comicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.testing.FakeComicBookAliasRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SaveComicBookAliasUseCaseTest {

    private val comic = comicBook(7, batmanComicBookSeries, "1")
    private val repository = FakeComicBookAliasRepository()
    private val save = SaveComicBookAliasUseCase(repository)

    @Test
    fun testTheAliasIsSavedTrimmed() = runTest {
        // When
        val result = save(comic, ComicBookAlias("  Batman: Rebirth ", " 0.5"))

        // Then
        assertEquals(Result.Success(ComicBookAlias("Batman: Rebirth", "0.5")), result)
        assertEquals(mapOf(comic.id to ComicBookAlias("Batman: Rebirth", "0.5")), repository.aliases)
    }

    @Test
    fun testAnAliasTheSameAsTheCatalogsTakesItOff() = runTest {
        // Given
        save(comic, ComicBookAlias("Detective"))

        // When
        val result = save(comic, ComicBookAlias("Batman", ""))

        // Then: nothing of the user's own is left, so the alias comes off
        assertEquals(Result.Success(ComicBookAlias.NONE), result)
        assertTrue(repository.aliases.isEmpty())
    }

    @Test
    fun testAnAliasTooLongIsRefused() = runTest {
        // When
        val result = save(comic, ComicBookAlias("x".repeat(101)))

        // Then
        assertEquals(Result.Failure(ApplicationError.InvalidInput("Title aliases are up to 100 characters.")), result)
        assertTrue(repository.aliases.isEmpty())
    }

    @Test
    fun testAFailedSaveSaysWhy() = runTest {
        // Given
        repository.error = ApplicationError.Offline

        // When
        val result = save(comic, ComicBookAlias("Detective"))

        // Then
        assertEquals(Result.Failure(ApplicationError.Offline), result)
    }
}
