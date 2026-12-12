package com.guturner.longbox.ui.collecting

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FEAT-34: a comic's detail page offers only the actions that fit where it was opened from. */
class ComicDetailOriginTest {

    @Test
    fun testFromTheLibraryCopiesAreManaged() {
        // Then
        assertTrue(ComicDetailOrigin.LIBRARY.managesCopies)
    }

    @Test
    fun testFromNewReleasesCopiesAreNotManaged() {
        // Then: browsing the week's releases
        assertFalse(ComicDetailOrigin.NEW_RELEASES.managesCopies)
    }

    @Test
    fun testFromThePullListCopiesAreNotManaged() {
        // Then
        assertFalse(ComicDetailOrigin.PULL_LIST.managesCopies)
    }
}
