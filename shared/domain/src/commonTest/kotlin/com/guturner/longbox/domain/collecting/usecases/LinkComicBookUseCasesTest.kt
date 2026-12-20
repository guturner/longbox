package com.guturner.longbox.domain.collecting.usecases

import com.guturner.longbox.domain.collecting.repositories.ComicBookCollectionLinkRepository
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.Result
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LinkComicBookUseCasesTest {

    private val calls = mutableListOf<String>()
    private val links = object : ComicBookCollectionLinkRepository {
        override suspend fun linkComicBookCollectionEntry(
            entryId: ComicBookCollectionEntryId,
            comicBookId: ComicBookId,
        ): Result<Unit> {
            calls += "link ${entryId.value} ${comicBookId.value}"
            return Result.Success(Unit)
        }

        override suspend fun unlinkComicBookCollectionEntry(entryId: ComicBookCollectionEntryId): Result<Unit> {
            calls += "unlink ${entryId.value}"
            return Result.Success(Unit)
        }
    }

    @Test
    fun testAScanIsLinkedAndUnlinkedByHand() = runTest {
        // When (FIX-93)
        LinkComicBookUseCase(links)(ComicBookCollectionEntryId("e1"), ComicBookId(42))
        UnlinkComicBookUseCase(links)(ComicBookCollectionEntryId("e1"))

        // Then
        assertEquals(listOf("link e1 42", "unlink e1"), calls)
    }
}
