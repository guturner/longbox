package com.guturner.longbox.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopSettingsAndStorageTest {
    private val dir: File = createTempDirectory("longbox-desktop").toFile()

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun testWithNoSettingsYetTheServerIsThePlaceholder() {
        // When
        val config = DesktopConfig.load(dir)

        // Then: Settings opens on its own for this
        assertEquals(DesktopConfig(DEFAULT_SERVER_URL, "", ""), config)
    }

    @Test
    fun testSettingsSurviveARestartAndKeepKeysThisVersionDoesNotKnow() {
        // Given: a settings file with a key from another version
        File(dir, "longbox.properties").writeText("theme=dark\n")

        // When
        DesktopConfig("https://nas.ts.net", "client.apps.googleusercontent.com", "GOCSPX-x").save(dir)

        // Then
        assertEquals(DesktopConfig("https://nas.ts.net", "client.apps.googleusercontent.com", "GOCSPX-x"), DesktopConfig.load(dir))
        assertTrue("theme=dark" in File(dir, "longbox.properties").readText())
    }

    @Test
    fun testTheAppDataFolderIsMadeIfMissing() {
        // When
        val appDir = appDataDir()

        // Then
        assertEquals("Longbox", appDir.name)
        assertTrue(appDir.isDirectory)
    }

    @Test
    fun testTheFileStoreReadsBackWhatItWroteAndForgetsWhatItDeleted() = runBlocking {
        // Given
        val store = FileKeyValueStore(dir)

        // When
        store.write("outbox", """{"changes":[]}""")
        store.write("outbox", """{"changes":[1]}""")
        val written = store.read("outbox")
        store.delete("outbox")

        // Then: the last write, with no temp files left behind, and nothing once deleted
        assertEquals("""{"changes":[1]}""", written)
        assertNull(store.read("outbox"))
        assertEquals(emptyList(), dir.listFiles()!!.map { it.name })
    }

    @Test
    fun testNothingWrittenYetReadsAsNothing() = runBlocking {
        // When
        val value = FileKeyValueStore(dir).read("never-written")

        // Then
        assertNull(value)
    }

    @Test
    fun testALaterReleaseIsNewer() {
        // Then
        assertTrue(isNewer("1.2.4", "1.2.3"))
        assertTrue(isNewer("1.10.0", "1.9.9"))
        assertTrue(isNewer("2", "1.9"))
        assertFalse(isNewer("1.2.3", "1.2.3"))
        assertFalse(isNewer("1.2.2", "1.2.3"))
        assertFalse(isNewer("0.1.0-beta", "0.1.0"))
    }

    @Test
    fun testTheReleaseIsReadFromGitHubsAnswer() = runBlocking {
        // Given
        val github = """{"tag_name": "v0.2.0", "html_url": "https://github.com/guturner/longbox/releases/tag/v0.2.0", "draft": false}"""

        // When
        val release = fetchLatestRelease { url ->
            assertEquals("https://api.github.com/repos/guturner/longbox/releases/latest", url)
            github
        }

        // Then
        assertEquals(ReleaseInfo("0.2.0", "https://github.com/guturner/longbox/releases/tag/v0.2.0"), release)
    }

    @Test
    fun testNoReleaseWhenGitHubCannotBeReachedOrSaysNothingUseful() = runBlocking {
        // Then
        assertNull(fetchLatestRelease { throw IOException("offline") })
        assertNull(fetchLatestRelease { """{"message":"API rate limit exceeded"}""" })
        assertNull(parseRelease("""{"tag_name":"v1.0.0"}"""))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun testSettingsSaveWhatWasTypedTrimmed() = runComposeUiTest {
        // Given
        var saved: DesktopConfig? = null
        setContent { SettingsDialog(DesktopConfig(DEFAULT_SERVER_URL, "", ""), onSave = { saved = it }, onDismiss = {}) }

        // When
        onNodeWithText(DEFAULT_SERVER_URL).performTextClearance()
        onNodeWithText("Server URL").performTextInput("https://nas.ts.net/")
        onNodeWithText("Google OAuth Client ID").performTextInput(" client.apps.googleusercontent.com ")
        onNodeWithText("Google OAuth Client Secret").performTextInput(" GOCSPX-x ")
        onNodeWithText("Save & connect").performClick()

        // Then
        assertEquals(DesktopConfig("https://nas.ts.net", "client.apps.googleusercontent.com", "GOCSPX-x"), saved)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun testSettingsCannotBeSavedWithoutAServer() = runComposeUiTest {
        // Given
        var dismissed = false
        setContent { SettingsDialog(DesktopConfig(DEFAULT_SERVER_URL, "", ""), onSave = {}, onDismiss = { dismissed = true }) }

        // When
        onNodeWithText(DEFAULT_SERVER_URL).performTextClearance()
        onNodeWithText("Cancel").performClick()

        // Then
        onNodeWithText("Save & connect").assertIsNotEnabled()
        assertTrue(dismissed)
    }
}
