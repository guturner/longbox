package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.Fixtures
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.sorting.constants.ComicBookCollectionSortField
import com.guturner.longbox.domain.sorting.constants.ContainerKind
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** FEAT-37: naming an unnamed container from the first and last titles inside. */
class ContainerAutoNameTest {

    private var nextId = 1L

    /** A resolved comic of [title], added at [addedAt]. */
    private fun comic(
        title: String,
        number: String = "1",
        addedAt: Long = nextId,
    ) = Fixtures.comicBookCollectionEntry(
        Fixtures.comicBook(nextId++, ComicBookSeries(ComicBookSeriesId(title.hashCode().toLong()), title, title, 1, 2016), number),
        addedAtMillis = addedAt,
        state = ComicBookCollectionEntryLifecycleState.IN_BOX,
    )

    @Test
    fun testOneWordTitleTakesItsFirstFiveLetters() {
        assertEquals("BATMA", ContainerAutoName.abbreviate("Batman"))
        assertEquals("FLASH", ContainerAutoName.abbreviate("Flash"))
        assertEquals("HULK", ContainerAutoName.abbreviate("Hulk"))
    }

    @Test
    fun testTwoWordTitleTakesThreeAndTwo() {
        assertEquals("SUISQ", ContainerAutoName.abbreviate("Suicide Squad"))
        assertEquals("ABSBA", ContainerAutoName.abbreviate("Absolute Batman"))
        assertEquals("BATRO", ContainerAutoName.abbreviate("Batman and Robin"))
    }

    @Test
    fun testThreeOrMoreWordsTakeInitialsUpToFive() {
        assertEquals("LSH", ContainerAutoName.abbreviate("Legion of Super Heroes"))
        assertEquals("TTSAS", ContainerAutoName.abbreviate("Teen Titans Spotlight and Annuals Special Extra"))
        assertEquals("GLC", ContainerAutoName.abbreviate("Green Lantern Corps"))
    }

    @Test
    fun testSmallWordsDontCount() {
        // Articles and "of" as well as the conjunctions, so the issue's LSH example holds
        assertEquals("FLASH", ContainerAutoName.abbreviate("The Flash"))
        assertEquals("BBB", ContainerAutoName.abbreviate("Batman: The Brave and the Bold"))
        assertEquals("SWAMP", ContainerAutoName.abbreviate("A Swamp"))
        assertEquals("THEN", ContainerAutoName.abbreviate("And Then"))
        // Only small words: keep them rather than come up empty
        assertEquals("THE", ContainerAutoName.abbreviate("The"))
        assertEquals("ANDOR", ContainerAutoName.abbreviate("And Or"))
    }

    @Test
    fun testPunctuationJoinsAWordAndDigitsCount() {
        assertEquals("SPIDE", ContainerAutoName.abbreviate("Spider-Man"))
        assertEquals("XMEN", ContainerAutoName.abbreviate("X-Men"))
        assertEquals("BATMA", ContainerAutoName.abbreviate("  Batman!  "))
        assertEquals("200AD", ContainerAutoName.abbreviate("2000 AD"))
        assertEquals("", ContainerAutoName.abbreviate("  !?  "))
    }

    @Test
    fun testNameIsFirstAndLastInTheDefaultOrder() {
        // Given: added out of order; the default order is by series
        val entries = listOf(comic("Suicide Squad"), comic("Batman"), comic("Legion of Super Heroes"))

        // When / Then
        assertEquals("BATMA-SUISQ", ContainerAutoName.of(entries))
    }

    @Test
    fun testNameFollowsTheContainersOwnSort() {
        // Given
        val entries = listOf(comic("Suicide Squad"), comic("Batman"), comic("Legion of Super Heroes"))
        val zToA = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.TITLE, ascending = false)))

        // When / Then
        assertEquals("SUISQ-BATMA", ContainerAutoName.of(entries, zToA))
    }

    @Test
    fun testNameFollowsASortByArcAlias() {
        // Given: Batman's arc has an alias that files after Suicide Squad's arc
        val knightfall = StoryArcRef(StoryArcId(1), "Knightfall")
        val absolutePower = StoryArcRef(StoryArcId(2), "Absolute Power")
        val batman = comic("Batman").let { it.copy(comicBook = it.comicBook?.copy(storyArcs = listOf(absolutePower))) }
        val squad = comic("Suicide Squad").let { it.copy(comicBook = it.comicBook?.copy(storyArcs = listOf(knightfall))) }
        val byAlias = ComicBookCollectionSortSpec(listOf(ComicBookCollectionSortLevel(ComicBookCollectionSortField.EVENT_ALIAS)))
        val aliases = StoryArcAliases.of(listOf(UserStoryArc(UserStoryArcId("ap"), "Absolute Power", catalogId = absolutePower.id, alias = "Zeta")))

        // When / Then
        assertEquals("SUISQ-BATMA", ContainerAutoName.of(listOf(batman, squad), byAlias, aliases))
        assertEquals("BATMA-SUISQ", ContainerAutoName.of(listOf(batman, squad), byAlias))
    }

    @Test
    fun testOneTitleIsNamedOnce() {
        assertEquals("BATMA", ContainerAutoName.of(listOf(comic("Batman", "1"), comic("Batman", "2"))))
    }

    @Test
    fun testUnresolvedScansAreSkippedAndNoneLeavesNoName() {
        // Given: a scan the catalog hasn't resolved, which sorts last
        val unresolved = Fixtures.comicBookCollectionEntry(null, addedAtMillis = 99, state = ComicBookCollectionEntryLifecycleState.IN_BOX)

        // Then
        assertEquals("BATMA-FLASH", ContainerAutoName.of(listOf(unresolved, comic("The Flash"), comic("Batman"))))
        assertNull(ContainerAutoName.of(listOf(unresolved)))
        assertNull(ContainerAutoName.of(emptyList()))
    }

    @Test
    fun testPlaceholderByKind() {
        assertEquals("New Stack", ContainerAutoName.placeholder(ContainerKind.STACK))
        assertEquals("New Short Box", ContainerAutoName.placeholder(ContainerKind.SHORT_BOX))
        assertEquals("New Long Box", ContainerAutoName.placeholder(ContainerKind.LONG_BOX))
    }
}
