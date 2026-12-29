package com.guturner.longbox.desktop

import kotlinx.coroutines.runBlocking
import java.net.HttpURLConnection
import java.net.URI
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The desktop app's side of signing in with a browser (RFC 8252). Here the test is the browser; the loopback server is real. */
class LoopbackSignInTest {
    private var browserTab: Thread? = null
    private var shown: String? = null
    private var returnTo: String? = null

    private fun visit(address: String): HttpURLConnection = URI(address).toURL().openConnection() as HttpURLConnection

    @Test
    fun testTheBrowserComesBackToThisMachineWithTheAnswer() = runBlocking {
        // Given
        val signIn = LoopbackSignIn(
            openBrowser = { page ->
                browserTab = thread {
                    assertEquals(404, visit("${page}favicon.ico").responseCode)
                    shown = visit("$page?code=c&state=s").inputStream.bufferedReader().readText()
                }
            },
            timeoutMillis = 5_000,
        )

        // When
        val cameBackTo = signIn.open { it.also { address -> returnTo = address } }
        browserTab?.join()

        // Then: a loopback IP literal (RFC 8252 §8.3), and a page in the browser saying it's done
        assertTrue(Regex("""http://127\.0\.0\.1:\d+/""").matches(returnTo.orEmpty()), returnTo)
        assertEquals("$returnTo?code=c&state=s", cameBackTo)
        assertTrue("return to Longbox" in shown.orEmpty())
    }

    @Test
    fun testWithNoPageToOpenTheBrowserStaysShut() = runBlocking {
        // Given
        var opened = false

        // When
        val cameBackTo = LoopbackSignIn(openBrowser = { opened = true }).open {
            returnTo = it
            null
        }

        // Then: and nothing is left listening
        assertNull(cameBackTo)
        assertEquals(false, opened)
        assertFailsWith<java.net.ConnectException> { visit(returnTo!!).responseCode }
        Unit
    }

    @Test
    fun testABrowserThatNeverComesBackGivesUp() = runBlocking {
        // When
        val cameBackTo = LoopbackSignIn(openBrowser = {}, timeoutMillis = 200).open { it }

        // Then
        assertNull(cameBackTo)
    }
}
