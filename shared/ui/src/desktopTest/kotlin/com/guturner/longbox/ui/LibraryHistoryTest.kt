package com.guturner.longbox.ui

import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionQueryFilter
import com.guturner.longbox.domain.sorting.entities.Container
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryHistoryTest {

    private val box = Container(ContainerId("box-1"), "Batman box", ContainerKind.LONG_BOX, entryCount = 12, createdAtEpochMillis = 0L)
    private val boxView = LibraryView(box, ComicBookCollectionQueryFilter(containerIds = setOf(box.id)))
    private val writerView = LibraryView(filter = ComicBookCollectionQueryFilter(writerIds = setOf(ComicBookCreatorId(7))))

    @Test
    fun testANewLibraryShowsThePreparedView() {
        // Given
        val history = LibraryHistory()
        history.prepare(boxView)

        // When
        val shown = history.enter("a")

        // Then
        assertEquals(boxView, shown)
    }

    @Test
    fun testANewLibraryWithNothingPreparedShowsEverything() {
        // Given
        val history = LibraryHistory()

        // When
        val shown = history.enter("a")

        // Then
        assertEquals(LibraryView(), shown)
    }

    @Test
    fun testBackToAContainerShowsThatContainerAgain() {
        // Given: a box, then a writer's comics opened from one of its comics (FIX-74)
        val history = LibraryHistory()
        history.prepare(boxView)
        history.enter("box")
        history.leave("box", boxView.filter)
        history.prepare(writerView)
        history.enter("writer")
        history.leave("writer", writerView.filter)

        // When: back to the box's screen
        val shown = history.enter("box")

        // Then
        assertEquals(boxView, shown)
    }

    @Test
    fun testBackKeepsTheSearchTypedBeforeLeaving() {
        // Given
        val history = LibraryHistory()
        history.prepare(boxView)
        history.enter("box")
        val searched = boxView.filter.copy(text = "robin")
        history.leave("box", searched)

        // When
        val shown = history.enter("box")

        // Then
        assertEquals(LibraryView(box, searched), shown)
    }

    @Test
    fun testAPreparedViewIsUsedOnlyOnce() {
        // Given
        val history = LibraryHistory()
        history.prepare(writerView)
        history.enter("writer")

        // When: another library opens with nothing prepared
        val shown = history.enter("other")

        // Then
        assertEquals(LibraryView(), shown)
    }

    @Test
    fun testPoppedLibrariesAreForgotten() {
        // Given
        val history = LibraryHistory()
        history.enter("a")
        history.enter("b")

        // When
        history.retainOnly(setOf("a"))

        // Then
        assertEquals(1, history.size)
    }
}
