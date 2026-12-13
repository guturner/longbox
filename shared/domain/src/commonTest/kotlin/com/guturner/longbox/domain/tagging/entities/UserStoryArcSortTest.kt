package com.guturner.longbox.domain.tagging.entities

import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.tagging.constants.UserStoryArcSortField
import kotlin.test.Test
import kotlin.test.assertEquals

/** FIX-98: the arcs list sorts by name or alias, either way round. */
class UserStoryArcSortTest {

    // Aliases named after the boxes (FEAT-47), on arcs whose own names sort the other way.
    private val owls = UserStoryArc(UserStoryArcId("o"), "Court of Owls", alias = "1.1 - Court of Owls")
    private val zeroYear = UserStoryArc(UserStoryArcId("z"), "Zero Year", alias = "1.2 - Zero Year")
    private val endgame = UserStoryArc(UserStoryArcId("e"), "Endgame", alias = "1.3 - Endgame")
    private val knightfall = UserStoryArc(UserStoryArcId("k"), "Knightfall")
    private val arcs = listOf(knightfall, zeroYear, owls, endgame)

    private fun sorted(
        field: UserStoryArcSortField,
        ascending: Boolean = true,
    ) = arcs.sortedWith(UserStoryArcSort(field, ascending).comparator)

    @Test
    fun testTheDefaultIsByAliasAToZ() {
        // Then
        assertEquals(UserStoryArcSort(UserStoryArcSortField.ALIAS, ascending = true), UserStoryArcSort.DEFAULT)
    }

    @Test
    fun testByAliasFilesArcsTheWayTheBoxesAre() {
        // Then: an arc with no alias goes under its name
        assertEquals(listOf(owls, zeroYear, endgame, knightfall), sorted(UserStoryArcSortField.ALIAS))
    }

    @Test
    fun testByAliasDescending() {
        // Then
        assertEquals(listOf(knightfall, endgame, zeroYear, owls), sorted(UserStoryArcSortField.ALIAS, ascending = false))
    }

    @Test
    fun testByNameIgnoresAliases() {
        // Then
        assertEquals(listOf(owls, endgame, knightfall, zeroYear), sorted(UserStoryArcSortField.NAME))
    }

    @Test
    fun testByNameDescending() {
        // Then
        assertEquals(listOf(zeroYear, knightfall, endgame, owls), sorted(UserStoryArcSortField.NAME, ascending = false))
    }

    @Test
    fun testCaseDoesntMatter() {
        // Given
        val lower = UserStoryArc(UserStoryArcId("a"), "batman: year one")
        val upper = UserStoryArc(UserStoryArcId("b"), "Court of Owls")

        // Then
        UserStoryArcSortField.entries.forEach { field ->
            assertEquals(listOf(lower, upper), listOf(upper, lower).sortedWith(UserStoryArcSort(field).comparator), "by $field")
        }
    }

    @Test
    fun testTiesGoByTheOtherFieldThenId() {
        // Given: two arcs given the same alias, and two of the user's own with the same name
        val nightOfOwls = UserStoryArc(UserStoryArcId("x"), "Night of Owls", alias = "Owls")
        val courtOfOwls = UserStoryArc(UserStoryArcId("y"), "Court of Owls", alias = "Owls")
        val first = UserStoryArc(UserStoryArcId("1"), "Reading order")
        val second = UserStoryArc(UserStoryArcId("2"), "Reading order")
        val byAlias = listOf(courtOfOwls, nightOfOwls, first, second)

        // Then: whichever order they came in
        val sort = UserStoryArcSort(UserStoryArcSortField.ALIAS).comparator
        assertEquals(byAlias, listOf(second, nightOfOwls, first, courtOfOwls).sortedWith(sort))
        assertEquals(byAlias, byAlias.reversed().sortedWith(sort))
    }

    @Test
    fun testTiesOnNameGoByAlias() {
        // Given: the same catalog name, told apart by alias
        val later = UserStoryArc(UserStoryArcId("a"), "Knightfall", alias = "2 - Knightfall")
        val earlier = UserStoryArc(UserStoryArcId("b"), "Knightfall", alias = "1 - Knightfall")

        // Then
        assertEquals(listOf(earlier, later), listOf(later, earlier).sortedWith(UserStoryArcSort(UserStoryArcSortField.NAME).comparator))
    }

    @Test
    fun testPunctuationDoesntMatter() {
        // Given: ComicVine quotes the series in its arc names
        val nightOfTheOwls = UserStoryArc(UserStoryArcId("n"), "\"Batman\" The Night of the Owls")
        val darkDesigns = UserStoryArc(UserStoryArcId("d"), "\"Batman\" Their Dark Designs")
        val catwoman = UserStoryArc(UserStoryArcId("c"), "\"Catwoman\" Nine Lives")
        val aquaman = UserStoryArc(UserStoryArcId("a"), "Aquaman: Andromeda")
        val zeroYear = UserStoryArc(UserStoryArcId("z"), "Zero Year")

        // When
        val listed = listOf(zeroYear, catwoman, darkDesigns, aquaman, nightOfTheOwls).sortedWith(UserStoryArcSort(UserStoryArcSortField.NAME).comparator)

        // Then: by their words, not with every quoted name ahead of the rest
        assertEquals(listOf(aquaman, nightOfTheOwls, darkDesigns, catwoman, zeroYear), listed)
    }

    @Test
    fun testTheSortKeyKeepsLettersDigitsAndSingleSpaces() {
        // Then
        assertEquals("batman the night of the owls", UserStoryArcSort.sortKey("\"Batman\" The Night of the Owls"))
        assertEquals("1001 new 52", UserStoryArcSort.sortKey("1.001 - New 52"))
        assertEquals("batmansuperman planet brainiac", UserStoryArcSort.sortKey("\"Batman/Superman\" Planet Brainiac"))
        assertEquals("futures end", UserStoryArcSort.sortKey("Future's End"))
    }
}
