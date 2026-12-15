package com.guturner.longbox.ui.collecting

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CollectionTitleTest {

    @Test
    fun testTitleShowsTheWholeCount() {
        // Then
        assertEquals("Longbox · 0", collectionTitle(0))
        assertEquals("Longbox · 1024", collectionTitle(1024))
    }

    @Test
    fun testTitleKeepsItsSizeBelowOneThousandComics() {
        // Then
        assertFalse(shrinksCollectionTitle(0))
        assertFalse(shrinksCollectionTitle(999))
    }

    @Test
    fun testTitleStepsDownFromOneThousandComics() {
        // Then
        assertTrue(shrinksCollectionTitle(1000))
        assertTrue(shrinksCollectionTitle(1024))
        assertTrue(shrinksCollectionTitle(12000))
    }
}
