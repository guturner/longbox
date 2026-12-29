package com.guturner.longbox.desktop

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
    fun testTheServerFromBeforeItWasChosenInTheAppIsCarriedOver() {
        // Given
        val file = File(dir, "longbox.properties")

        // Then: nothing on a fresh install, or while it was still the placeholder
        assertNull(serverFromProperties(dir))
        file.writeText("serverUrl=https\\://longbox.local\n")
        assertNull(serverFromProperties(dir))
        file.writeText("googleDesktopClientId=x\n")
        assertNull(serverFromProperties(dir))

        // Then
        file.writeText("serverUrl=https\\://nas.ts.net\ngoogleDesktopClientId=x\n")
        assertEquals("https://nas.ts.net", serverFromProperties(dir))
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
}
