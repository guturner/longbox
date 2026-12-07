package com.guturner.longbox.ui.collecting

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FEAT-34: a comic's detail page offers only the actions that fit where it was opened from. */
class ComicDetailOriginTest {

    @Test
    fun testFromTheLibraryEveryActionShows() {
        // Then
        assertTrue(ComicDetailOrigin.LIBRARY.managesCopies)
        assertTrue(ComicDetailOrigin.LIBRARY.offersTrackSeries)
    }

    @Test
    fun testFromNewReleasesCopiesAreNotManaged() {
        // Then: browsing the week's releases, but the series can still be tracked
        assertFalse(ComicDetailOrigin.NEW_RELEASES.managesCopies)
        assertTrue(ComicDetailOrigin.NEW_RELEASES.offersTrackSeries)
    }

    @Test
    fun testFromThePullListNeitherShows() {
        // Then: it's already on the pull list
        assertFalse(ComicDetailOrigin.PULL_LIST.managesCopies)
        assertFalse(ComicDetailOrigin.PULL_LIST.offersTrackSeries)
    }
}
