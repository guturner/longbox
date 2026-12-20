package com.guturner.longbox.ui.collecting

import androidx.compose.material3.Text
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.constants.ComicBookCollectionEntryLifecycleState
import com.guturner.longbox.domain.collecting.entities.CharacterRef
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookAlias
import com.guturner.longbox.domain.collecting.entities.ComicBookCollectionEntry
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.collecting.entities.StoryArc
import com.guturner.longbox.domain.collecting.entities.StoryArcRef
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.CharacterId
import com.guturner.longbox.domain.common.ComicBookCollectionEntryId
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.common.StoryArcId
import com.guturner.longbox.domain.common.UserStoryArcId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.domain.pulling.entities.PullListEntry
import com.guturner.longbox.domain.pulling.entities.PullListTracking
import com.guturner.longbox.domain.sorting.entities.StoryArcKey
import com.guturner.longbox.domain.tagging.constants.UserStoryArcColor
import com.guturner.longbox.domain.tagging.entities.UserStoryArcRef
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.common.UiMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The comic detail page's parts (FEAT-45). */
@OptIn(ExperimentalTestApi::class)
class ComicBookDetailSectionsTest {

    private val dcKo = StoryArcRef(StoryArcId(61292, IntegrationId.COMICVINE), "DC K.O.")

    private val comic = ComicBook(
        id = ComicBookId(153866),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(13340), "DC K.O.", "DC K.O.", 1, 2025),
        issueNumber = ComicBookIssueNumber("1"),
        title = null,
        coverDate = CalendarDate.parse("2025-12-01"),
        storeDate = CalendarDate.parse("2025-10-08"),
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = emptyList(),
        credits = emptyList(),
        storyArcs = listOf(dcKo),
        upc = null,
    )

    private fun copy(
        id: String,
        arcs: List<UserStoryArcRef> = emptyList(),
    ) = ComicBookCollectionEntry(
        id = ComicBookCollectionEntryId(id),
        scannedBarcode = "76194139215800111",
        state = ComicBookCollectionEntryLifecycleState.IN_BOX,
        comicBook = comic,
        ownedCoverName = "Cover A",
        addedAtEpochMillis = 0,
        containerName = "Long Box 1",
        userStoryArcs = arcs,
    )

    private val calls = mutableListOf<String>()

    @Test
    fun testTheHeaderShowsPublisherAndDateBadges() = runComposeUiTest {
        // When
        setContent { DetailHeader(comic) }

        // Then: the year without parentheses, and dates as YYYY-MM-DD
        onNodeWithText("DC K.O. (2025) #1").assertExists()
        onNodeWithText("DC Comics").assertExists()
        onNodeWithText("Released 2025-10-08").assertExists()
        onNodeWithText("Cover 2025-12-01").assertExists()
    }

    @Test
    fun testTheHeaderShowsTheAliasAndItsPencil() = runComposeUiTest {
        // Given: only the issue number is the user's own (FEAT-48)
        var edits = 0
        setContent { DetailHeader(comic, ComicBookAlias(issueNumber = "0.5"), onEditAlias = { edits++ }) }

        // When
        onNodeWithTag(DETAIL_EDIT_ALIAS_TAG).performClick()

        // Then: the catalog's title stands in for the part left out
        onNodeWithTag(DETAIL_ALIAS_TAG).assertTextEquals("Alias: DC K.O. #0.5")
        onNodeWithContentDescription("Edit alias").assertExists()
        assertEquals(1, edits)
    }

    @Test
    fun testAHeaderWithoutAnAliasOrEditingShowsNeither() = runComposeUiTest {
        // When
        setContent { DetailHeader(comic) }

        // Then
        onNodeWithTag(DETAIL_ALIAS_TAG).assertDoesNotExist()
        onNodeWithTag(DETAIL_EDIT_ALIAS_TAG).assertDoesNotExist()
    }

    @Test
    fun testAHeaderWithoutDatesHasNoBadges() = runComposeUiTest {
        // When
        setContent { DetailHeader(comic.copy(storeDate = null, coverDate = null, title = "Into the Ring")) }

        // Then
        onNodeWithText("“Into the Ring”").assertExists()
        onNodeWithText("Released", substring = true).assertDoesNotExist()
    }

    @Test
    fun testASectionFoldsAway() = runComposeUiTest {
        // Given
        setContent { CollapsibleSection("Credits") { Text("Scott Snyder") } }

        // When / Then
        onNodeWithText("Scott Snyder").assertExists()
        onNodeWithText("Credits").performClick()
        onNodeWithText("Scott Snyder").assertDoesNotExist()
        onNodeWithText("Credits").performClick()
        onNodeWithText("Scott Snyder").assertExists()
    }

    @Test
    fun testALongSummaryCanBeShownInFull() = runComposeUiTest {
        // Given
        setContent { ExpandableText((1..30).joinToString("\n") { "Line $it of the solicitation." }) }

        // When / Then
        onNodeWithText("Show more").performClick()
        onNodeWithText("Show less").assertExists()
        onNodeWithText("Show less").performClick()
        onNodeWithText("Show more").assertExists()
    }

    @Test
    fun testAShortSummaryHasNoShowMore() = runComposeUiTest {
        // When
        setContent { ExpandableText("You want to get nuts? Let's get nuts!") }

        // Then
        onNodeWithTag(DETAIL_SUMMARY_TAG).assertExists()
        onNodeWithTag(DETAIL_SHOW_MORE_TAG).assertDoesNotExist()
    }

    private fun ComposeUiTest.showArcs(
        arcs: List<DetailArc>,
        details: Map<StoryArcId, Loadable<StoryArc>> = emptyMap(),
        editable: Boolean = true,
    ) = setContent {
        StoryArcsSection(
            arcs = arcs,
            details = details,
            onExpandArc = { calls += "expand ${it.value}" },
            onOpenArc = { calls += "open ${it.name}" },
            onShowInLibrary = { calls += "library $it" },
            onEdit = { calls += "edit" }.takeIf { editable },
        )
    }

    @Test
    fun testStoryArcsStartFoldedAndOpenByName() = runComposeUiTest {
        // Given
        val arc = StoryArc(dcKo.id, "DC K.O.", "A cosmic tournament.", null)
        showArcs(DetailArc.of(comic, emptyList()), mapOf(dcKo.id to Loadable.Ready(arc)))

        // When / Then
        onNodeWithText("DC K.O.").assertDoesNotExist()
        onNodeWithText("Story Arcs (1)").performClick()
        onNodeWithText("DC K.O.").performClick()
        onNodeWithText("A cosmic tournament.").assertExists()
        onNodeWithText("Open arc").performClick()
        onNodeWithText("Show in library").performClick()
        assertEquals(listOf("expand 61292", "open DC K.O.", "library ${StoryArcKey.Catalog(dcKo.id)}"), calls)
    }

    @Test
    fun testAnArcStillLoadingOrFailedSaysSo() = runComposeUiTest {
        // Given
        val failed = Loadable.Failed(UiMessage("Can't reach the server."))
        showArcs(DetailArc.of(comic, emptyList()), mapOf(dcKo.id to failed))

        // When
        onNodeWithText("Story Arcs (1)").performClick()
        onNodeWithText("DC K.O.").performClick()

        // Then
        onNodeWithText("Can't reach the server.").assertExists()
    }

    @Test
    fun testTheEditButtonWorksWithoutUnfolding() = runComposeUiTest {
        // Given
        showArcs(DetailArc.of(comic, emptyList()))

        // When
        onNodeWithContentDescription("Edit arcs").performClick()

        // Then
        assertEquals(listOf("edit"), calls)
        onNodeWithText("DC K.O.").assertDoesNotExist()
    }

    @Test
    fun testNoEditButtonWhenArcsCantBeEdited() = runComposeUiTest {
        // Given / When
        showArcs(emptyList(), editable = false)

        // Then
        onNodeWithTag(DETAIL_EDIT_ARCS_TAG).assertDoesNotExist()
        onNodeWithText("Story Arcs").performClick()
        onNodeWithText("No story arcs.").assertExists()
    }

    @Test
    fun testAnArcOfYourOwnOpensInTheLibraryOnly() = runComposeUiTest {
        // Given
        val mine = UserStoryArcRef(UserStoryArcId("a1"), "Reading order", UserStoryArcColor.RED)
        showArcs(DetailArc.of(comic.copy(storyArcs = emptyList()), listOf(copy("c1", listOf(mine)))))

        // When
        onNodeWithText("Story Arcs (1)").performClick()
        onNodeWithText("Reading order").performClick()

        // Then: nothing to look up, and nothing to open
        onNodeWithText("One of your own arcs.").assertExists()
        onNodeWithText("Open arc").assertDoesNotExist()
        assertTrue(calls.isEmpty())
    }

    @Test
    fun testArcsMergeCatalogAndYourOwn() {
        // Given: DC K.O. saved from the catalog in red, and an arc of the user's own on another copy
        val saved = UserStoryArcRef(UserStoryArcId("a1"), "DC K.O. (mine)", UserStoryArcColor.RED, catalogId = dcKo.id)
        val mine = UserStoryArcRef(UserStoryArcId("a2"), "Reading order")

        // When
        val arcs = DetailArc.of(comic, listOf(copy("c1", listOf(saved)), copy("c2", listOf(saved, mine))))

        // Then: the catalog's arc once, in the user's colour, then theirs
        assertEquals(
            listOf(
                DetailArc("DC K.O.", dcKo.id, UserStoryArcColor.RED, StoryArcKey.Catalog(dcKo.id)),
                DetailArc("Reading order", null, null, StoryArcKey.Custom(UserStoryArcId("a2"))),
            ),
            arcs,
        )
    }

    @Test
    fun testYourCollectionMovesAndRemoves() = runComposeUiTest {
        // Given
        setContent {
            YourCollectionSection(
                listOf(copy("c1")),
                managesCopies = true,
                onMove = { calls += "move ${it.value}" },
                onRemove = { calls += "remove ${it.value}" },
            )
        }

        // When
        onNodeWithText("Move").performClick()
        onNodeWithText("Remove").performClick()

        // Then: no arc chips here any more
        onNodeWithText("Long Box 1").assertExists()
        assertEquals(listOf("move c1", "remove c1"), calls)
    }

    @Test
    fun testACopyLinkedByHandSaysSoAndCanBeUnlinked() = runComposeUiTest {
        // Given: Metron lists another barcode for the issue (FIX-93)
        val linked = copy("c1").copy(isLinkedByHand = true, comicBook = comic.copy(upc = "76194139215800111"), scannedBarcode = "76194139215800211")
        setContent {
            YourCollectionSection(listOf(linked), managesCopies = true, onMove = {}, onRemove = {}, onUnlink = { calls += "unlink ${it.id.value}" })
        }

        // When
        onNodeWithText("Unlink").performClick()

        // Then
        onNodeWithTag(DETAIL_LINKED_BY_HAND_TAG).assertExists()
        onNodeWithText("Linked by hand").assertExists()
        onNodeWithText("Scanned: 76194139215800211").assertExists()
        onNodeWithText("Metron lists: 76194139215800111").assertExists()
        assertEquals(listOf("unlink c1"), calls)
    }

    @Test
    fun testACopyMatchedByMetronHasNoNotice() = runComposeUiTest {
        // When
        setContent { YourCollectionSection(listOf(copy("c1")), managesCopies = true, onMove = {}, onRemove = {}) }

        // Then
        onNodeWithTag(DETAIL_LINKED_BY_HAND_TAG).assertDoesNotExist()
    }

    @Test
    fun testBrowsedCopiesCantBeMoved() = runComposeUiTest {
        // When
        setContent { YourCollectionSection(listOf(copy("c1")), managesCopies = false, onMove = {}, onRemove = {}) }

        // Then
        onNodeWithText("Cover A").assertExists()
        onNodeWithText("Move").assertDoesNotExist()
    }

    @Test
    fun testPullListSwitches() = runComposeUiTest {
        // Given
        setContent {
            PullListSection(
                comic,
                PullListTracking(tracksSeries = true, tracksIssue = false, alsoCoveredBy = null),
                onTrackSeries = { calls += "series $it" },
                onTrackIssue = { calls += "issue $it" },
            )
        }

        // When
        onNodeWithTag(DETAIL_TRACK_SERIES_TAG).assertIsOn().performClick()
        onNodeWithTag(DETAIL_TRACK_ISSUE_TAG).assertIsOff().performClick()

        // Then
        onNodeWithText("Track DC K.O. (2025)").assertExists()
        onNodeWithText("Track just #1").assertExists()
        assertEquals(listOf("series false", "issue true"), calls)
    }

    @Test
    fun testPullListSaysWhatElseCoversTheIssue() = runComposeUiTest {
        // When
        setContent { PullListSection(comic, PullListTracking(false, false, PullListEntry.ByPublisher("DC Comics")), {}, {}) }

        // Then
        onNodeWithText("Already on your pull list through DC Comics.").assertExists()
    }

    private val batman = CharacterRef(CharacterId(1), "Batman")
    private val superman = CharacterRef(CharacterId(1807, IntegrationId.COMICVINE), "Superman")

    @Test
    fun testCharactersStartFoldedAndOpenTheLibrary() = runComposeUiTest {
        // Given (FEAT-49)
        setContent { CharactersSection(listOf(batman, superman)) { calls += "library $it" } }

        // When / Then: a long cast stays out of the way until asked for
        onNodeWithText("Batman").assertDoesNotExist()
        onNodeWithText("Characters (2)").performClick()
        onNodeWithTag(DETAIL_CHARACTERS_TAG).assertExists()
        onNodeWithText("Superman").performClick()
        assertEquals(listOf("library ${superman.id}"), calls)
    }

    @Test
    fun testNoCharactersMeansNoSection() = runComposeUiTest {
        // Given: none credited, or none looked up yet
        setContent { CharactersSection(emptyList()) { calls += "library $it" } }

        // Then
        onNodeWithText("Characters", substring = true).assertDoesNotExist()
    }
}
