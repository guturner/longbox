package com.guturner.longbox.domain.sorting.entities

import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.ContainerId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.crediting.constants.ComicBookCreatorRole
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorCredit
import com.guturner.longbox.domain.crediting.entities.ComicBookCreatorRef
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.sorting.entities.StoryArcAliases
import com.guturner.longbox.domain.tagging.entities.UserStoryArc
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FEAT-35: collection-wide search on the shelves. */
class CollectionSearchTest {

    private val dcBox = ContainerId("dc-box")
    private val imageBox = ContainerId("image-box")

    private fun entry(
        id: String,
        publisher: Int,
        series: String,
        issue: String,
        container: ContainerId? = null,
        writer: String? = null,
        arc: String? = null,
        year: Int? = null,
        barcode: String = "7596060955820011$id".take(17),
        characters: List<String>? = null,
    ): ComicBookCollectionEntry {
        val pub = when (publisher) {
            1 -> ComicBookPublisher(PublisherId(1), "DC Comics")
            else -> ComicBookPublisher(PublisherId(2), "Image Comics")
        }
        val comicId = id.hashCode().toLong()
        val comic = ComicBook(
            id = ComicBookId(comicId),
            publisher = pub,
            series = ComicBookSeries(ComicBookSeriesId(comicId), series, series, 1, 2024),
            issueNumber = ComicBookIssueNumber(issue),
            title = null,
            coverDate = null,
            summary = null,
            coverA = ComicBookCover("Cover A", null, null),
            variantCovers = emptyList(),
            upc = null,
            credits = listOfNotNull(writer?.let { ComicBookCreatorCredit(ComicBookCreatorRef(ComicBookCreatorId(1), it), setOf(ComicBookCreatorRole.WRITER)) }),
            storyArcs = listOfNotNull(arc?.let { StoryArcRef(StoryArcId(1), it) }),
            storeDate = year?.let { CalendarDate(it, 1, 1) },
            characters = characters?.mapIndexed { i, name -> CharacterRef(CharacterId(i + 1L), name) },
        )
        return ComicBookCollectionEntry(
            id = ComicBookCollectionEntryId(id),
            scannedBarcode = barcode,
            state = ComicBookCollectionEntryLifecycleState.IN_STACK,
            comicBook = comic,
            ownedCoverName = null,
            addedAtEpochMillis = 0,
            containerId = container,
            containerName = container?.value,
        )
    }

    private val batman30 = entry("1", 1, "Batman", "30", dcBox, writer = "Tom King", arc = "City of Bane", year = 2017)
    private val batman45 = entry("2", 1, "Batman", "45", dcBox, writer = "Tom King", year = 2018)
    private val batman60 = entry("3", 1, "Batman", "60", null, writer = "Tom King", year = 2019)
    private val saga12 = entry("4", 2, "Saga", "12", imageBox, writer = "Brian K. Vaughan", year = 2013)
    private val batmanRobin = entry("5", 1, "Batman and Robin", "1", dcBox, year = 2009)
    private val all = listOf(batman30, batman45, batman60, saga12, batmanRobin)

    private fun hits(text: String) = all.filter { CollectionSearch.matches(it, CollectionSearch.parse(text)) }

    @Test
    fun testTheIssuesExampleQuery() {
        // When
        val query = CollectionSearch.parse("publisher IS DC Comics AND IssueNumber BETWEEN 30 AND 50")

        // Then
        assertEquals(
            listOf(
                SearchClause.Compare(SearchField.PUBLISHER, SearchOperator.IS, "DC Comics"),
                SearchClause.Compare(SearchField.ISSUE, SearchOperator.BETWEEN, "30", "50"),
            ),
            query.clauses,
        )
        assertEquals(listOf(batman30, batman45), hits("publisher IS DC Comics AND IssueNumber BETWEEN 30 AND 50"))
    }

    @Test
    fun testKeywordsAreCaseInsensitive() {
        // Then
        assertEquals(listOf(batman30, batman45), hits("publisher is dc comics and issue between 30 and 50"))
    }

    @Test
    fun testAnAndInsideAValueStaysInTheValue() {
        // Then: "and" not followed by a field is part of the series name
        assertEquals(listOf(batmanRobin), hits("series IS Batman and Robin"))
        assertEquals(listOf(batmanRobin), hits("series IS \"Batman and Robin\""))
    }

    @Test
    fun testContainsAndComparisons() {
        // Then
        assertEquals(listOf(batman30, batman45, batman60), hits("writer CONTAINS king"))
        assertEquals(listOf(batman45, batman60), hits("year >= 2018"))
        assertEquals(listOf(batman60), hits("year>2018 AND series is batman"))
        assertEquals(listOf(saga12), hits("publisher IS NOT DC Comics"))
    }

    @Test
    fun testPlainWordsMatchAnywhere() {
        // Then
        assertEquals(listOf(batman30), hits("bane"))
        assertEquals(listOf(saga12), hits("vaughan saga"))
    }

    @Test
    fun testABarcodeFindsItsComic() {
        // Then: all 17 digits find the one issue; the 12-digit UPC alone finds every issue printed with it
        assertEquals(listOf(batman45), hits("barcode = ${batman45.scannedBarcode}"))
        assertEquals(all, hits("barcode = ${batman45.scannedBarcode?.take(12)}"))
    }

    @Test
    fun testAClauseStillBeingTypedIsLeftOut() {
        // When
        val query = CollectionSearch.parse("publisher IS DC Comics AND writer")

        // Then: the shelves keep showing the complete part
        assertEquals(listOf(SearchClause.Compare(SearchField.PUBLISHER, SearchOperator.IS, "DC Comics")), query.clauses)
        assertNull(query.problem)
    }

    @Test
    fun testAMissingOperatorIsExplained() {
        // Then
        assertNotNull(CollectionSearch.parse("publisher dc").problem)
        assertNotNull(CollectionSearch.parse("year IS soon").problem)
        assertNotNull(CollectionSearch.parse("publisher BETWEEN a AND b").problem)
    }

    @Test
    fun testTheSearchSaysWhichContainersHaveMatches() {
        // When
        val result = CollectionSearch.search(all, CollectionSearch.parse("series is batman"))!!

        // Then
        assertEquals(3, result.matchCount)
        assertEquals(setOf(dcBox), result.containerIds)
        assertEquals(1, result.unsortedCount)
        assertEquals(2, result.matchesByContainer[dcBox])
    }

    @Test
    fun testNothingToSearchForDimsNothing() {
        // Then
        assertNull(CollectionSearch.search(all, CollectionSearch.parse("")))
        assertNull(CollectionSearch.search(all, CollectionSearch.parse("publisher")))
    }

    private fun suggest(text: String) = CollectionSearch.suggest(text, all).map { it.text }

    @Test
    fun testSuggestsFieldsFirst() {
        // Then
        assertTrue("PUBLISHER " in suggest(""))
        assertEquals(listOf("PUBLISHER "), suggest("pub"))
    }

    @Test
    fun testSuggestsOperatorsForTheField() {
        // Then
        assertEquals(listOf("publisher IS ", "publisher CONTAINS ", "publisher IS NOT "), suggest("publisher "))
        assertEquals(listOf("issue IS ", "issue IS NOT "), suggest("issue i"))
        assertTrue("issue BETWEEN " in suggest("issue "))
    }

    @Test
    fun testSuggestsTheCollectionsOwnValuesMostCommonFirst() {
        // Then
        assertEquals(listOf("publisher IS DC Comics ", "publisher IS Image Comics "), suggest("publisher IS "))
        assertEquals(listOf("series IS Batman ", "series IS \"Batman and Robin\" "), suggest("series IS bat"))
    }

    @Test
    fun testSuggestsAndAfterAFinishedClauseThenTheNextField() {
        // Then
        assertEquals("publisher IS DC Comics AND ", suggest("publisher IS DC Comics ").first())
        assertTrue("publisher IS DC Comics AND ISSUE " in suggest("publisher IS DC Comics AND "))
        // A field name half typed after AND
        assertEquals(listOf("publisher IS DC Comics AND ISSUE "), suggest("publisher IS DC Comics AND iss"))
    }

    @Test
    fun testSuggestsTheAndBetweenBounds() {
        // Then
        assertEquals(listOf("issue BETWEEN 30 AND "), suggest("issue BETWEEN 30 "))
        assertEquals(emptyList(), suggest("issue BETWEEN 30 AND "))
        assertEquals(listOf("issue BETWEEN 30 AND 50 AND "), suggest("issue BETWEEN 30 AND 50 "))
    }

    @Test
    fun testFreeTextIsNotMistakenForAField() {
        // Then
        assertFalse(suggest("batman").any { it.startsWith("publisher") })
    }

    @Test
    fun testKeywordsAreInCapitalsAndValuesAsTheyAre() {
        // Then: PUBLISHER, then PUBLISHER IS, then the value in its own case, then AND
        assertEquals("PUBLISHER", CollectionSearch.suggest("pub", all).single().label)
        assertEquals(listOf("PUBLISHER IS", "PUBLISHER CONTAINS", "PUBLISHER IS NOT"), CollectionSearch.suggest("PUBLISHER ", all).map { it.label })
        assertEquals("DC Comics", CollectionSearch.suggest("PUBLISHER IS d", all).first().label)
        assertEquals("AND", CollectionSearch.suggest("PUBLISHER IS DC Comics ", all).first().label)
    }

    @Test
    fun testPickingSuggestionsBuildsTheQueryInThatStyle() {
        // Given: each pick's text is the next query
        var query = CollectionSearch.suggest("", all).first { it.label == "PUBLISHER" }.text
        query = CollectionSearch.suggest(query, all).first { it.label == "PUBLISHER IS" }.text
        query = CollectionSearch.suggest(query, all).first { it.label == "DC Comics" }.text
        query = CollectionSearch.suggest(query, all).first { it.label == "AND" }.text
        query = CollectionSearch.suggest(query, all).first { it.label == "ARC" }.text
        query = CollectionSearch.suggest(query, all).first { it.label == "ARC CONTAINS" }.text

        // Then
        assertEquals("PUBLISHER IS DC Comics AND ARC CONTAINS ", query)
        assertEquals(listOf(batman30), hits(query + "bane"))
    }

    @Test
    fun testArcsCanBeSearchedByTheUsersAliasForThem() {
        // Given: the user calls City of Bane "Bane Saga" (FEAT-46)
        val aliases = StoryArcAliases.of(listOf(UserStoryArc(UserStoryArcId("cob"), "City of Bane", catalogId = StoryArcId(1), alias = "Bane Saga")))
        val query = CollectionSearch.parse("arc is \"bane saga\"")

        // When / Then: by alias, by its own name still, and in plain words
        assertEquals(listOf(batman30), all.filter { CollectionSearch.matches(it, query, aliases) })
        assertEquals(emptyList(), all.filter { CollectionSearch.matches(it, query) })
        assertEquals(listOf(batman30), all.filter { CollectionSearch.matches(it, CollectionSearch.parse("arc is \"City of Bane\""), aliases) })
        assertEquals(listOf(batman30), all.filter { CollectionSearch.matches(it, CollectionSearch.parse("saga batman"), aliases) })
        assertEquals(1, CollectionSearch.search(all, query, aliases)?.matchCount)
        assertTrue("Bane Saga" in CollectionSearch.suggest("arc is ba", all, aliases).map { it.label })
    }

    @Test
    fun testComicsCanBeSearchedByTheUsersTitleAndIssueNumberForThem() {
        // Given: Saga #12 filed as "Batman" #0.5, for the test's sake (FEAT-48)
        val aliased = saga12.copy(alias = ComicBookAlias("Batman", "0.5"))
        val comics = listOf(batman30, aliased)

        // When / Then: by the alias, by the catalog's still, and in plain words
        assertEquals(listOf(batman30, aliased), comics.filter { CollectionSearch.matches(it, CollectionSearch.parse("series is batman")) })
        assertEquals(listOf(aliased), comics.filter { CollectionSearch.matches(it, CollectionSearch.parse("series is saga")) })
        assertEquals(listOf(aliased), comics.filter { CollectionSearch.matches(it, CollectionSearch.parse("issue < 1")) })
        assertEquals(listOf(aliased), comics.filter { CollectionSearch.matches(it, CollectionSearch.parse("issue is 12")) })
        assertEquals(listOf(aliased), comics.filter { CollectionSearch.matches(it, CollectionSearch.parse("0.5")) })
    }

    private val castOfThree = entry("6", 1, "Detective Comics", "1027", dcBox, characters = listOf("Batman", "Catwoman", "Alfred Pennyworth"))
    private val catwomanSolo = entry("7", 1, "Catwoman", "1", null, characters = listOf("Catwoman"))
    private val notLookedUp = entry("8", 1, "Detective Comics", "1028", dcBox)
    private val withCasts = all + listOf(castOfThree, catwomanSolo, notLookedUp)

    private fun castHits(text: String) = withCasts.filter { CollectionSearch.matches(it, CollectionSearch.parse(text)) }

    @Test
    fun testCharactersCanBeSearchedByName() {
        // Then (FEAT-49)
        assertEquals(listOf(castOfThree), castHits("character IS batman"))
        assertEquals(listOf(castOfThree, catwomanSolo), castHits("character CONTAINS cat"))
        assertEquals(listOf(castOfThree), castHits("characters IS Catwoman AND series IS Detective Comics"))
    }

    @Test
    fun testACharacterIsNotAWholeComicWithoutThem() {
        // Then: comics without a cast (or none looked up yet) don't have Catwoman
        assertEquals(withCasts - listOf(castOfThree, catwomanSolo), castHits("character IS NOT Catwoman"))
    }

    @Test
    fun testPlainWordsFindCharactersToo() {
        // Then: "alfred" is only in a cast
        assertEquals(listOf(castOfThree), castHits("alfred"))
    }

    @Test
    fun testCharactersAreSuggested() {
        // When
        val fields = CollectionSearch.suggest("char", withCasts).map { it.text }
        val values = CollectionSearch.suggest("character IS cat", withCasts).map { it.text }

        // Then: the field, then the collection's own characters, most common first
        assertEquals(listOf("CHARACTER "), fields)
        assertEquals(listOf("character IS Catwoman "), values)
    }

    @Test
    fun testAnUnresolvedScanIsFoundOnlyByItsBarcodeAndContainer() {
        // Given: a scan the catalog hasn't matched, so nothing is known about its comic
        val scan = batman30.copy(comicBook = null, scannedBarcode = "76194138548000111")
        fun finds(text: String) = CollectionSearch.matches(scan, CollectionSearch.parse(text))

        // Then
        for (field in listOf("publisher", "series", "writer", "artist", "creator", "arc", "character")) assertFalse(finds("$field CONTAINS a"), field)
        assertFalse(finds("issue >= 0"))
        assertFalse(finds("year >= 0"))
        assertTrue(finds("container IS dc-box"))
        assertTrue(finds("barcode = 761941385480"))
        assertTrue(finds("761941385480"))
    }

    @Test
    fun testComparisonsIncludeTheirBoundsOnlyWhenTheySaySo() {
        // Then: Batman #30 (2017), #45 (2018) and #60 (2019), Saga #12 (2013), Batman and Robin #1 (2009)
        assertEquals(listOf(batman30, saga12, batmanRobin), hits("issue <= 30"))
        assertEquals(listOf(saga12, batmanRobin), hits("issue < 30"))
        assertEquals(listOf(batman60), hits("issue > 45"))
        assertEquals(listOf(batman45, batman60), hits("issue >= 45"))
        assertEquals(listOf(batman30, batman45), hits("year BETWEEN 2017 AND 2018"))
        assertEquals(listOf(batman30, batman60, saga12, batmanRobin), hits("year != 2018"))
        assertEquals(listOf(batman45, batman60, saga12, batmanRobin), hits("barcode != ${batman30.scannedBarcode}"))
    }

    @Test
    fun testAClauseStillBeingTypedNarrowsNothing() {
        // Then
        assertEquals(all, hits("year BETWEEN"))
        assertEquals(all, hits("year BETWEEN 2017"))
        assertEquals(all, hits("year BETWEEN 2017 AND"))
        assertEquals(all, hits("publisher IS"))
        assertEquals(all, hits("\"\""))
    }

    @Test
    fun testQuotedWordsAreNeverFieldsOrOperators() {
        // Then: looked for as written, anywhere on the comic
        assertEquals(listOf(SearchClause.Anywhere("publisher")), CollectionSearch.parse("\"publisher\"").clauses)
        assertNotNull(CollectionSearch.parse("publisher \"is\" DC").problem)
    }

    @Test
    fun testAScanNotLookedUpYetMatchesOnlyItsBarcode() {
        // Given: a scan the catalog hasn't matched, with nothing else known about it
        val scan = batman30.copy(comicBook = null, containerId = null, containerName = null)
        fun finds(text: String) = CollectionSearch.matches(scan, CollectionSearch.parse(text))

        // Then
        listOf("publisher", "series", "writer", "artist", "creator", "arc", "character").forEach { field ->
            assertFalse(finds("$field CONTAINS a"), field)
        }
        assertFalse(finds("issue IS 30"))
        assertFalse(finds("year IS 2017"))
        assertTrue(finds("barcode IS ${scan.scannedBarcode}"))
    }

    @Test
    fun testABarcodeMatchesAnyIssueOfItsUpcButNoPartOfAnAddOn() {
        // Given
        val barcode = batman30.scannedBarcode.orEmpty()

        // Then
        assertTrue(batman30 in hits("barcode IS ${barcode.take(12)}"))
        assertEquals(emptyList(), hits("barcode IS ${barcode.take(14)}"))
        assertEquals(emptyList(), hits("barcode IS batman"))
        assertFalse(batman30 in hits("barcode IS NOT ${barcode.take(12)}"))
    }

    @Test
    fun testAComicWithoutABarcodeIsFoundByEverythingElse() {
        // Given (FEAT-55)
        val withoutBarcode = batman30.copy(scannedBarcode = null)
        fun finds(text: String) = CollectionSearch.matches(withoutBarcode, CollectionSearch.parse(text))

        // Then
        assertTrue(finds("series IS Batman"))
        assertTrue(finds("bane"))
        assertFalse(finds("barcode = 759606095582"))
        assertFalse(finds("null"))
        assertTrue(finds("barcode != 759606095582"))
    }
}
