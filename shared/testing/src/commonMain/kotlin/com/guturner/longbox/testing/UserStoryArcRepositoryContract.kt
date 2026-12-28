package com.guturner.longbox.testing

import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import com.guturner.longbox.domain.tagging.entities.UserStoryArcDraft
import com.guturner.longbox.domain.tagging.entities.UserStoryArcSort
import com.guturner.longbox.domain.tagging.repositories.UserStoryArcRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * What a [UserStoryArcRepository] does, whether it's the fake the use case, view model and screen tests use or the real
 * one against the real server (`StoryArcsAgainstServerTest` in `:e2e`).
 */
abstract class UserStoryArcRepositoryContract {

    /** An account with no arcs yet, seen from one of its devices. */
    interface Account {
        val arcs: UserStoryArcRepository

        /** Adds a comic to the collection. */
        suspend fun givenComic(): ComicBookCollectionEntryId

        /** The names of the arcs on each comic, as the collection has them once it's refreshed. */
        suspend fun arcsOnComics(): Map<ComicBookCollectionEntryId, List<String>>

        /** The arcs as another of the account's devices finds them. A fake is the account, so it's its own other device. */
        suspend fun onAnotherDevice(): UserStoryArcRepository = arcs
    }

    /** Runs [test] on a fresh account. */
    protected abstract fun onAnAccount(test: suspend Account.() -> Unit): TestResult

    private fun Result<UserStoryArc>.arc(): UserStoryArc = assertIs<Result.Success<UserStoryArc>>(this).value

    private fun assertRefused(result: Result<UserStoryArc>) = assertIs<ApplicationError.InvalidInput>(assertIs<Result.Failure>(result).error)

    private suspend fun Account.shown(): List<UserStoryArc> = arcs.observeArcs().first()

    /** What another device shows once it has refreshed. */
    private suspend fun Account.shownElsewhere(): List<UserStoryArc> =
        onAnotherDevice().also { assertIs<Result.Success<Unit>>(it.refreshArcs()) }.observeArcs().first()

    @Test
    fun testArcsAreListedByNameEverywhere() = onAnAccount {
        // When: the names' case doesn't count
        val owls = arcs.createArc(UserStoryArcDraft("  Court of Owls ", "Gotham's oldest secret.", color = UserStoryArcColor.PINK, alias = "1.1")).arc()
        val zoo = arcs.createArc(UserStoryArcDraft("absolute zoo", catalogId = StoryArcId(501))).arc()

        // Then
        assertEquals(UserStoryArc(owls.id, "Court of Owls", "Gotham's oldest secret.", null, UserStoryArcColor.PINK, null, "1.1"), owls)
        assertEquals(listOf(zoo, owls), shown())
        assertEquals(listOf(zoo, owls), shownElsewhere())
    }

    @Test
    fun testTheSameArcIsNotAddedTwice() = onAnAccount {
        // Given: one of the user's own, and one from the catalog
        val owls = arcs.createArc(UserStoryArcDraft("Owls")).arc()
        val zoo = arcs.createArc(UserStoryArcDraft("The Zoo", catalogId = StoryArcId(501))).arc()

        // Then: a name is taken by an arc of the user's own, a catalog arc by its id whatever it's called
        assertRefused(arcs.createArc(UserStoryArcDraft("OWLS")))
        assertRefused(arcs.createArc(UserStoryArcDraft("Zoo", catalogId = StoryArcId(501))))
        assertRefused(arcs.updateArc(zoo.id, UserStoryArcDraft("owls")))
        assertRefused(arcs.createArc(UserStoryArcDraft(" ")))
        assertEquals(listOf(owls, zoo), shown())
        arcs.createArc(UserStoryArcDraft("Owls", catalogId = StoryArcId(502))).arc()
    }

    @Test
    fun testAChangedArcIsChangedEverywhereAndOnItsComics() = onAnAccount {
        // Given
        val arc = arcs.createArc(UserStoryArcDraft("Owls")).arc()
        val comic = givenComic()
        assertIs<Result.Success<Unit>>(arcs.attachArc(arc.id, listOf(comic)))

        // When
        val changed = arcs.updateArc(arc.id, UserStoryArcDraft("Court of Owls")).arc()

        // Then
        assertEquals(UserStoryArc(arc.id, "Court of Owls"), changed)
        assertEquals(listOf(changed), shown())
        assertEquals(listOf(changed), shownElsewhere())
        assertEquals(mapOf(comic to listOf("Court of Owls")), arcsOnComics())
        assertEquals(Result.Failure(ApplicationError.NotFound), arcs.updateArc(MISSING, UserStoryArcDraft("Nowhere")))
    }

    @Test
    fun testAnArcGoesOnAComicAndComesOffAgain() = onAnAccount {
        // Given
        val arc = arcs.createArc(UserStoryArcDraft("Owls")).arc()
        val comic = givenComic()

        // When: attached, and attached again
        repeat(2) { assertIs<Result.Success<Unit>>(arcs.attachArc(arc.id, listOf(comic))) }
        val on = arcsOnComics()

        // When: detached, and detached again
        repeat(2) { assertIs<Result.Success<Unit>>(arcs.detachArc(arc.id, comic)) }

        // Then
        assertEquals(mapOf(comic to listOf("Owls")), on)
        assertEquals(mapOf(comic to emptyList()), arcsOnComics())
        assertEquals(Result.Failure(ApplicationError.NotFound), arcs.attachArc(MISSING, listOf(comic)))
        assertEquals(Result.Failure(ApplicationError.NotFound), arcs.detachArc(MISSING, comic))
    }

    @Test
    fun testADeletedArcIsGoneEverywhereAndOffItsComics() = onAnAccount {
        // Given
        val arc = arcs.createArc(UserStoryArcDraft("Owls")).arc()
        val comic = givenComic()
        arcs.attachArc(arc.id, listOf(comic))

        // When
        assertIs<Result.Success<Unit>>(arcs.deleteArc(arc.id))

        // Then: and deleting it again, as another device may have, is no trouble
        assertTrue(shown().isEmpty())
        assertTrue(shownElsewhere().isEmpty())
        assertEquals(mapOf(comic to emptyList()), arcsOnComics())
        assertIs<Result.Success<Unit>>(arcs.deleteArc(arc.id))
    }

    @Test
    fun testHowTheListIsSortedIsKept() = onAnAccount {
        // Given: the default until one's chosen
        assertEquals(UserStoryArcSort.DEFAULT, arcs.observeSort().first())
        val sort = UserStoryArcSort(UserStoryArcSortField.ALIAS, ascending = false)

        // When
        assertIs<Result.Success<Unit>>(arcs.saveSort(sort))

        // Then
        assertEquals(sort, arcs.observeSort().first())
        assertEquals(sort, onAnotherDevice().also { it.refreshArcs() }.observeSort().first())
    }

    private companion object {
        val MISSING = UserStoryArcId("00000000-0000-0000-0000-000000000000")
    }
}
