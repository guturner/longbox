package com.guturner.longbox.ui.collecting

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.collecting.entities.ComicBook
import com.guturner.longbox.domain.collecting.entities.ComicBookCover
import com.guturner.longbox.domain.collecting.entities.ComicBookIssueNumber
import com.guturner.longbox.domain.collecting.entities.ComicBookSeries
import com.guturner.longbox.domain.common.ComicBookId
import com.guturner.longbox.domain.common.ComicBookSeriesId
import com.guturner.longbox.domain.common.PublisherId
import com.guturner.longbox.domain.crediting.entities.ComicBookPublisher
import com.guturner.longbox.presentation.collecting.states.ComicBookAliasEditorState
import com.guturner.longbox.presentation.common.UiMessage
import kotlin.test.Test
import kotlin.test.assertEquals

/** The user's own title and issue number for a comic, from the pencil on its page (FEAT-48). */
@OptIn(ExperimentalTestApi::class)
class ComicBookAliasDialogTest {

    private val comic = ComicBook(
        id = ComicBookId(1),
        publisher = ComicBookPublisher(PublisherId(2), "DC Comics"),
        series = ComicBookSeries(ComicBookSeriesId(3), "Batman: Rebirth", "Batman: Rebirth", 1, 2016),
        issueNumber = ComicBookIssueNumber("1"),
        title = null,
        coverDate = null,
        storeDate = null,
        summary = null,
        coverA = ComicBookCover("Cover A", null, null),
        variantCovers = emptyList(),
        credits = emptyList(),
        storyArcs = emptyList(),
        upc = null,
    )

    @Test
    fun testTypingAndSaving() = runComposeUiTest {
        // Given: the dialog as the screen drives it
        val calls = mutableListOf<String>()
        var state by mutableStateOf(ComicBookAliasEditorState())
        setContent {
            ComicBookAliasDialog(
                comic = comic,
                state = state,
                onTitleChange = { state = state.copy(title = it) },
                onIssueNumberChange = { state = state.copy(issueNumber = it) },
                onSave = { calls += "save" },
                onClear = { calls += "clear" },
                onDismiss = { calls += "dismiss" },
            )
        }

        // When
        onNodeWithTag(ALIAS_TITLE_FIELD_TAG).performTextInput("Batman")
        onNodeWithTag(ALIAS_ISSUE_NUMBER_FIELD_TAG).performTextInput("0.5")
        onNodeWithTag(ALIAS_SAVE_TAG).performClick()
        onNodeWithTag(ALIAS_CLEAR_TAG).performClick()
        onNodeWithText("Cancel").performClick()

        // Then
        assertEquals(ComicBookAliasEditorState("Batman", "0.5"), state)
        assertEquals(listOf("save", "clear", "dismiss"), calls)
    }

    @Test
    fun testTheCatalogsTitleAndNumberShowUnderTheFields() = runComposeUiTest {
        // When
        setContent { ComicBookAliasDialog(comic, ComicBookAliasEditorState(), {}, {}, {}, {}, {}) }

        // Then
        onNodeWithText("Catalog: Batman: Rebirth").assertExists()
        onNodeWithText("Catalog: #1").assertExists()
    }

    @Test
    fun testAnAliasTooLongCantBeSaved() = runComposeUiTest {
        // When
        setContent { ComicBookAliasDialog(comic, ComicBookAliasEditorState(title = "x".repeat(101)), {}, {}, {}, {}, {}) }

        // Then
        onNodeWithText("Title aliases are up to 100 characters.").assertExists()
        onNodeWithTag(ALIAS_SAVE_TAG).assertIsNotEnabled()
    }

    @Test
    fun testWhileSavingNothingElseCanBeDone() = runComposeUiTest {
        // When
        setContent { ComicBookAliasDialog(comic, ComicBookAliasEditorState(title = "Batman", isSaving = true), {}, {}, {}, {}, {}) }

        // Then
        onNodeWithText("Saving…").assertExists()
        onNodeWithTag(ALIAS_SAVE_TAG).assertIsNotEnabled()
        onNodeWithTag(ALIAS_CLEAR_TAG).assertIsNotEnabled()
    }

    @Test
    fun testAFailedSaveSaysWhy() = runComposeUiTest {
        // When
        setContent {
            ComicBookAliasDialog(comic, ComicBookAliasEditorState(title = "Batman", message = UiMessage("Can't reach the server.")), {}, {}, {}, {}, {})
        }

        // Then: and it can be tried again
        onNodeWithText("Can't reach the server.").assertExists()
        onNodeWithTag(ALIAS_SAVE_TAG).assertIsEnabled()
    }
}
