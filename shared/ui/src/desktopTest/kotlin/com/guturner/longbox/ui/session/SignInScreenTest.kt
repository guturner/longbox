package com.guturner.longbox.ui.session

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.entities.ServerAddress
import com.guturner.longbox.domain.session.entities.ServerConnection
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.domain.session.usecases.ConnectToServerUseCase
import com.guturner.longbox.presentation.session.views.ServerConnectionViewModel
import com.guturner.longbox.presentation.session.views.SessionViewModel
import com.guturner.longbox.testing.FakeServerConnectionRepository
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Getting in: choosing a server (FIX-103), then signing in to it. */
@OptIn(ExperimentalTestApi::class)
class SignInScreenTest {
    private val reached = mutableListOf<String>()

    private val platform = object : PlatformServices {
        override suspend fun openSignIn(pageFor: suspend (returnTo: String) -> String?): String? = pageFor("app://back")?.let { "app://back?guy" }
        override suspend fun prepareToReach(host: String) {
            reached += host
        }
        override val scanner: ScannerContent? = null
    }

    private fun ComposeUiTest.typeAddress(address: String) = onNode(hasSetTextAction()).performTextReplacement(address)

    @Test
    fun testASignInThatFailsSaysWhy() = runComposeUiTest {
        // Given: an account that isn't on the server's allow-list
        val sessions = object : SessionRepository {
            override val isSignedIn = MutableStateFlow(false)

            override suspend fun restoreSession(): Boolean = false

            override suspend fun startSignIn(returnTo: String): Result<String> = Result.Success("https://longbox.test/sign-in")

            override suspend fun finishSignIn(returnedTo: String): Result<Unit> = Result.Failure(ApplicationError.InvalidInput("Not invited: $returnedTo"))

            override suspend fun signOut() = Unit
        }
        var changing = false
        val viewModel = SessionViewModel(sessions)
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform) { SignInScreen(viewModel, ServerChoice("https://nas.example") { changing = true }) }
        }

        // When
        click("Sign in with Google")

        // Then: and it may be the wrong server
        awaitText("Not invited: app://back?guy").assertIsDisplayed()
        onNodeWithText("Longbox Server:").assertIsDisplayed()
        onNodeWithText("Change server").assertDoesNotExist()
        click("https://nas.example")
        assertTrue(changing)
    }

    @Test
    fun testAFreshInstallConnectsToTheAddressTyped() = runComposeUiTest {
        // Given
        val servers = FakeServerConnectionRepository(reachable = mutableMapOf("https://nas.example" to "mine"))
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform) { ConnectScreen(ServerConnectionViewModel(ConnectToServerUseCase(servers))) }
        }

        // When: a typo first, then the right one, with the keyboard's Go
        typeAddress("nsa.example")
        click("Connect")
        awaitText("Nothing answered at that address. Check it, and that this device is on your home network or Tailscale.").assertIsDisplayed()
        typeAddress("nas.example")
        onNode(hasSetTextAction()).performImeAction()
        waitUntil(timeoutMillis = 5_000) { servers.connection.value != null }

        // Then: the platform was ready for each before it was tried
        assertEquals("https://nas.example", servers.connection.value?.address?.url)
        assertEquals(listOf("nsa.example", "nas.example"), reached)
    }

    @Test
    fun testMovingToADifferentServerIsConfirmedFirst() = runComposeUiTest {
        // Given
        val home = assertIs<Result.Success<ServerAddress>>(ServerAddress.parse("https://home.example")).value
        val servers = FakeServerConnectionRepository(ServerConnection(home, "mine"), mutableMapOf("https://friend.example" to "theirs"))
        val viewModel = ServerConnectionViewModel(ConnectToServerUseCase(servers), home.url)
        var dismissed = 0
        setContent { CompositionLocalProvider(LocalPlatform provides platform) { ChangeServerDialog(viewModel, onDismiss = { dismissed++ }) } }

        // Then
        onNodeWithText("Set Longbox Server").assertIsDisplayed()

        // When / Then: thinking better of it leaves everything
        typeAddress("friend.example")
        click("Connect")
        awaitText("Move to a different server?").assertIsDisplayed()
        click("Cancel")
        assertTrue(servers.hasLibrary)

        // When / Then
        click("Connect")
        click("Forget and move")
        waitUntil(timeoutMillis = 5_000) { dismissed == 1 }
        assertEquals("theirs", servers.connection.value?.serverId)
    }
}
