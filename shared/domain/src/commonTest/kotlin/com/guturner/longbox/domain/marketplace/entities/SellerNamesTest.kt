package com.guturner.longbox.domain.marketplace.entities

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SellerNamesTest {

    @Test
    fun testNormalizeTrimsAndDropsTheAt() {
        assertEquals("mycomicshop", SellerNames.normalize("  @mycomicshop "))
        assertEquals("tfaw.com_store-1", SellerNames.normalize("tfaw.com_store-1"))
    }

    @Test
    fun testNamesThatWouldBreakTheFilterAreRefused() {
        assertNull(SellerNames.normalize("a|b"))
        assertNull(SellerNames.normalize("shop}"))
        assertNull(SellerNames.normalize("two words"))
        assertNull(SellerNames.normalize(""))
        assertNull(SellerNames.normalize("x".repeat(65)))
    }

    @Test
    fun testAddSkipsRepeatsAndStopsWhenFull() {
        assertEquals(listOf("mycomicshop"), SellerNames.add(listOf("mycomicshop"), "MyComicShop"))
        assertEquals(listOf("a1"), SellerNames.add(listOf("a1"), "not valid!"))
        val full = (1..SellerNames.MAX_SELLERS).map { "seller$it" }
        assertEquals(full, SellerNames.add(full, "one-more"))
    }
}
