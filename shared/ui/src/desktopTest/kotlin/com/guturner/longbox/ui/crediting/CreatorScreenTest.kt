package com.guturner.longbox.ui.crediting

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import coil3.ImageLoader
import coil3.PlatformContext
import com.guturner.longbox.domain.collecting.usecases.LookupComicBookCreatorInCatalogUseCase
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.CalendarDate
import com.guturner.longbox.domain.common.ComicBookCreatorId
import com.guturner.longbox.domain.crediting.entities.ComicBookCreator
import com.guturner.longbox.presentation.crediting.views.CreatorViewModel
import com.guturner.longbox.ui.FakeCatalog
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.NOWHERE
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.components.LocalCoverImageLoader
import com.guturner.longbox.ui.crediting.CreatorScreen
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class CreatorScreenTest {

    private val lee = ComicBookCreator(ComicBookCreatorId(1), "Stan Lee", "Excelsior!", null, CalendarDate(1922, 12, 28), CalendarDate(2018, 11, 12))
    private val snyder = ComicBookCreator(ComicBookCreatorId(2), "Scott Snyder", null, null, null, null)
    private val catalog = FakeCatalog(creators = listOf(lee, snyder))
    private val shown = mutableListOf<String>()

    private fun ComposeUiTest.show(creator: ComicBookCreator) = setContent {
        CompositionLocalProvider(LocalPlatform provides FakePlatform()) {
            CreatorScreen(
                CreatorViewModel(creator.id, LookupComicBookCreatorInCatalogUseCase(catalog)),
                NOWHERE,
                onShowAsWriter = { shown += "written" },
                onShowAsArtist = { shown += "drawn" },
            )
        }
    }

    @Test
    fun testTheCreatorsLifeAndWorkInTheLibrary() = runComposeUiTest {
        // Given
        show(lee)

        // Then
        awaitText("Excelsior!").assertIsDisplayed()
        onNodeWithText("Born 1922-12-28").assertIsDisplayed()
        onNodeWithText("Died 2018-11-12").assertIsDisplayed()

        // When
        click("My books they wrote")
        click("…drew")

        // Then
        assertEquals(listOf("written", "drawn"), shown)
    }

    @Test
    fun testWhatTheCatalogDoesntKnowIsLeftOut() = runComposeUiTest {
        // When
        show(snyder)

        // Then
        awaitText("No biography yet.").assertIsDisplayed()
        onNodeWithText("Born", substring = true).assertDoesNotExist()
        onNodeWithText("Died", substring = true).assertDoesNotExist()
    }

    @Test
    fun testNeverOpenedBeforeAndNoSignal() = runComposeUiTest {
        // Given
        catalog.failure = ApplicationError.Offline

        // When
        show(lee)

        // Then
        awaitText("Can't reach the server. Is Tailscale connected?").assertIsDisplayed()
        onNodeWithText("Creator").assertIsDisplayed()
    }

    @Test
    fun testThePhotoComesByWayOfThePlatform() = runComposeUiTest {
        // Given: the web app fetches pictures through its own server
        val fetched = mutableSetOf<String>()
        val web = object : PlatformServices by FakePlatform() {
            override fun imageUrl(original: String): String = original.replace("https://static.metron.cloud", "/images").also { fetched += it }
        }
        val miller = ComicBookCreator(ComicBookCreatorId(3), "Frank Miller", null, "https://static.metron.cloud/miller.jpg", null, null)

        // When
        setContent {
            CompositionLocalProvider(LocalPlatform provides web, LocalCoverImageLoader provides ImageLoader(PlatformContext.INSTANCE)) {
                CreatorScreen(CreatorViewModel(miller.id, LookupComicBookCreatorInCatalogUseCase(FakeCatalog(creators = listOf(miller)))), NOWHERE, {}, {})
            }
        }

        // Then
        await { onAllNodes(hasContentDescription("Frank Miller")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(setOf("/images/miller.jpg"), fetched)
    }
}
