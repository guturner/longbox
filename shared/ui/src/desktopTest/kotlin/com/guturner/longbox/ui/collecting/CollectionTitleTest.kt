package com.guturner.longbox.ui.collecting

import kotlin.test.Test
import kotlin.test.assertEquals

class CollectionTitleTest {

    @Test
    fun testTitleShowsTheWholeCount() {
        // Then
        assertEquals("Longbox · 0", collectionTitle(0))
        assertEquals("Longbox · 1024", collectionTitle(1024))
    }
}
