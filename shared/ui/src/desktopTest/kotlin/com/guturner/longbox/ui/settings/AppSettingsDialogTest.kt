package com.guturner.longbox.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.debugging.entities.ClientEnvironment
import com.guturner.longbox.domain.debugging.entities.DebugDump
import com.guturner.longbox.domain.debugging.entities.DebugDumpArchive
import com.guturner.longbox.domain.debugging.repositories.DebugDumpRepository
import com.guturner.longbox.domain.debugging.repositories.ServerDiagnosticsRepository
import com.guturner.longbox.domain.debugging.usecases.CreateDebugDumpUseCase
import com.guturner.longbox.domain.marketplace.repositories.PreferredSellerRepository
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.repositories.ApiUsageRepository
import com.guturner.longbox.presentation.debugging.constants.FileSaveResult
import com.guturner.longbox.presentation.debugging.views.DebugDumpViewModel
import com.guturner.longbox.presentation.marketplace.views.PreferredSellersViewModel
import com.guturner.longbox.ui.FakePlatform
import com.guturner.longbox.ui.FileSaver
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ThemeMode
import com.guturner.longbox.ui.await
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.components.CoverSize
import com.guturner.longbox.ui.session.ServerChoice
import com.guturner.longbox.ui.settings.AppSettingsDialog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AppSettingsDialogTest {

    private val repository = object : PreferredSellerRepository {
        var stored = listOf("tfaw", "mycomicshop")
        var failure: ApplicationError? = null
        override suspend fun preferredSellers(): Result<List<String>> = failure?.let { Result.Failure(it) } ?: Result.Success(stored)
        override suspend fun save(sellers: List<String>): Result<List<String>> {
            stored = sellers
            return Result.Success(sellers)
        }
    }

    private fun ComposeUiTest.dragSeller(
        name: String,
        rows: Float,
    ) = onNodeWithContentDescription("Drag to reorder $name").performTouchInput {
        // In steps, as a finger moves; a row and its gap are 52dp or so.
        down(center)
        repeat(10) { moveBy(Offset(0f, rows * 60.dp.toPx() / 10)) }
        up()
    }

    private fun dialog(sellers: PreferredSellersViewModel? = PreferredSellersViewModel(repository)) = @Composable {
        AppSettingsDialog(
            coverSize = CoverSize.MEDIUM,
            themeMode = ThemeMode.SYSTEM,
            onCoverSizeChange = {},
            onThemeModeChange = {},
            onDismiss = {},
            preferredSellers = sellers,
        )
    }

    @Test
    fun testSectionsStartClosedAndOpenOneAtATime() = runComposeUiTest {
        // Given
        setContent(dialog())

        // Then: three headings, nothing open
        onNodeWithText("Cover Size").assertIsDisplayed()
        onNodeWithText("Marketplace").assertIsDisplayed()
        onNodeWithText("Theme").assertIsDisplayed()
        onNodeWithText(CoverSize.LARGE.label).assertDoesNotExist()

        // When
        onNodeWithText("Cover Size").performClick()
        waitForIdle()
        onNodeWithText(CoverSize.LARGE.label).assertIsDisplayed()
        onNodeWithText("Marketplace").performClick()
        waitForIdle()

        // Then: Marketplace open, Cover Size closed
        onNodeWithText(
            "Searching for a Pull List issue on eBay will prioritize these sellers in this order. Drag the handle on the left to reorder.",
        ).assertExists()
        onNodeWithText("1. tfaw").assertIsDisplayed()
        onNodeWithText("2. mycomicshop").assertIsDisplayed()
        onNodeWithText(CoverSize.LARGE.label).assertDoesNotExist()
    }

    @Test
    fun testRemovingASellerSavesTheList() = runComposeUiTest {
        // Given
        setContent(dialog())
        onNodeWithText("Marketplace").performClick()
        waitForIdle()

        // When
        onNodeWithContentDescription("Remove tfaw").performClick()
        waitForIdle()

        // Then
        assertEquals(listOf("mycomicshop"), repository.stored)
        onNodeWithText("1. mycomicshop").assertIsDisplayed()
    }

    @Test
    fun testNoMarketplaceSectionWithoutPreferredSellers() = runComposeUiTest {
        // Given / When
        setContent(dialog(sellers = null))

        // Then
        onNodeWithText("Marketplace").assertDoesNotExist()
    }

    @Test
    fun testSellersAreDraggedIntoOrder() = runComposeUiTest {
        // Given
        setContent(dialog())
        onNodeWithText("Marketplace").performClick()
        waitForIdle()

        // When / Then: down past the next, then back up
        dragSeller("tfaw", rows = 1f)
        await { repository.stored == listOf("mycomicshop", "tfaw") }
        dragSeller("tfaw", rows = -1f)
        await { repository.stored == listOf("tfaw", "mycomicshop") }

        // When / Then: past the end is still the end
        dragSeller("mycomicshop", rows = 1f)
        assertEquals(listOf("tfaw", "mycomicshop"), repository.stored)
    }

    @Test
    fun testSellersThatCantBeLoadedAreTriedAgain() = runComposeUiTest {
        // Given
        repository.failure = ApplicationError.Offline
        setContent(dialog())
        onNodeWithText("Marketplace").performClick()
        awaitText("Can't reach the server. Is Tailscale connected?")

        // When
        repository.failure = null
        click("Retry")

        // Then
        awaitText("1. tfaw").assertExists()
    }

    @Test
    fun testASellerNameThatIsntOneIsExplainedAndASectionClosesAgain() = runComposeUiTest {
        // Given
        setContent(dialog())
        onNodeWithText("Marketplace").performClick()
        awaitText("1. tfaw")

        // When
        onNode(hasSetTextAction()).performTextInput("not a seller!")
        click("Add")

        // Then
        await { onAllNodesWithText("1. tfaw").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf("tfaw", "mycomicshop"), repository.stored)

        // When
        onNodeWithText("Marketplace").performClick()

        // Then
        onNodeWithText("1. tfaw").assertDoesNotExist()
    }

    @Test
    fun testDebugToolsLeadToTheApiMonitorTheLogsAndADump() = runComposeUiTest {
        // Given
        val opened = mutableListOf<String>()
        val saved = mutableListOf<String>()
        var result = FileSaveResult.SAVED
        val platform = object : PlatformServices by FakePlatform() {
            override val fileSaver = FileSaver { fileName, _ ->
                saved += fileName
                result
            }
        }
        val dump = DebugDumpViewModel(
            CreateDebugDumpUseCase(
                MutableStateFlow(emptyList()),
                object : ApiUsageRepository {
                    override suspend fun findUsage(range: ApiUsageRange) = Result.Failure(ApplicationError.Offline)
                },
                object : ServerDiagnosticsRepository {
                    override val serverUrl = "https://longbox.test"
                    override suspend fun findDiagnostics() = Result.Failure(ApplicationError.Offline)
                },
                object : DebugDumpRepository {
                    override suspend fun pack(dump: DebugDump) = DebugDumpArchive("dump.zip", byteArrayOf(1))
                },
                nowMillis = { 0L },
            ),
        )
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform) {
                AppSettingsDialog(
                    coverSize = CoverSize.MEDIUM,
                    themeMode = ThemeMode.SYSTEM,
                    onCoverSizeChange = {},
                    onThemeModeChange = {},
                    onDismiss = {},
                    debugTools = DebugTools(dump, onOpenApiMonitor = { opened += "monitor" }, onOpenLogs = { opened += "logs" }),
                )
            }
        }
        assertTrue(onNodeWithText("Debug Tools").getUnclippedBoundsInRoot().top > onNodeWithText("Theme").getUnclippedBoundsInRoot().top)
        onNodeWithText("Debug Tools").performClick()
        waitForIdle()
        onNodeWithText(
            "A Debug Dump will generate a .zip file with your Longbox server's health, the last 60 minutes of Longbox logs, " +
                "and your current API usage metrics. Sign-in tokens are scrubbed.",
        ).assertExists()

        // When
        onNodeWithText("API Monitor").performClick()
        onNodeWithText("Logs").performClick()
        onNodeWithText("Debug Dump").performClick()

        // Then
        assertEquals(listOf("monitor", "logs"), opened)
        awaitText("Saved dump.zip")
        assertEquals(listOf("dump.zip"), saved)

        // When
        result = FileSaveResult.FAILED
        onNodeWithText("Debug Dump").performClick()

        // Then
        awaitText("Couldn't save the debug dump")
    }

    @Test
    fun testAboutComesLastWithTheVersionAndCredits() = runComposeUiTest {
        // Given
        val platform = object : PlatformServices by FakePlatform() {
            override val environment = ClientEnvironment(platform = "Test", appVersion = "1.2.3")
        }
        setContent { CompositionLocalProvider(LocalPlatform provides platform) { dialog()() } }
        assertTrue(onNodeWithText("About").getUnclippedBoundsInRoot().top > onNodeWithText("Theme").getUnclippedBoundsInRoot().top)

        // When
        onNodeWithText("About").performClick()
        waitForIdle()

        // Then
        onNodeWithText("Longbox Version: 1.2.3").assertExists()
        val credits = onNodeWithText("CC BY-SA 4.0: Metron, ComicVine").fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertEquals(
            listOf("https://metron.cloud", "https://comicvine.gamespot.com"),
            credits.getLinkAnnotations(0, credits.length).map { (it.item as LinkAnnotation.Url).url },
        )
    }

    @Test
    fun testTheServerSectionSaysWhichOneAndLeadsToChangingIt() = runComposeUiTest {
        // Given
        var changing = false
        setContent {
            AppSettingsDialog(
                coverSize = CoverSize.MEDIUM,
                themeMode = ThemeMode.SYSTEM,
                onCoverSizeChange = {},
                onThemeModeChange = {},
                onDismiss = {},
                server = ServerChoice("https://nas.example.ts.net") { changing = true },
            )
        }

        // When
        onNodeWithText("Server").performClick()
        waitForIdle()

        // Then
        onNodeWithText("https://nas.example.ts.net").assertIsDisplayed()
        onNodeWithText("Change server").performClick()
        assertTrue(changing)
    }

    @Test
    fun testTheWebAppHasNoServerToChange() = runComposeUiTest {
        // When
        setContent(dialog())

        // Then
        onNodeWithText("Server").assertDoesNotExist()
    }
}
