package com.guturner.longbox.server.sorting.persistence

import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortLevel
import com.guturner.longbox.domain.sorting.entities.ComicBookCollectionSortSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** How a container's comic order is kept in container.entry_sort. */
class EntrySortTextTest {

    private val titleThenNewestIssue = ComicBookCollectionSortSpec(
        listOf(
            ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE),
            ComicBookCollectionSortLevel(ComicBookCollectionSortField.ISSUE_NUMBER, false),
        ),
    )

    @Test
    fun testSortIsWrittenAsFieldsAndDirections() {
        // Then
        assertEquals("TITLE asc,ISSUE_NUMBER desc", asEntrySortText(titleThenNewestIssue))
    }

    @Test
    fun testTheDefaultOrderIsWrittenAsNull() {
        // Then
        assertNull(asEntrySortText(ComicBookCollectionSortSpec()))
    }

    @Test
    fun testSortIsReadBack() {
        // Then
        assertEquals(titleThenNewestIssue, asEntrySort("TITLE asc,ISSUE_NUMBER desc"))
        assertEquals(ComicBookCollectionSortSpec(), asEntrySort(null))
    }

    @Test
    fun testLevelsThatCannotBeReadAreLeftOut() {
        // Then
        assertEquals(
            ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE))),
            asEntrySort("SHOE_SIZE asc,garbage,TITLE asc"),
        )
    }
}
