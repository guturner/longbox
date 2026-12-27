package com.guturner.longbox.ui.session

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.runComposeUiTest
import com.guturner.longbox.domain.common.ApplicationError
import com.guturner.longbox.domain.common.Result
import com.guturner.longbox.domain.session.repositories.SessionRepository
import com.guturner.longbox.presentation.session.views.SessionViewModel
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.PlatformServices
import com.guturner.longbox.ui.ScannerContent
import com.guturner.longbox.ui.awaitText
import com.guturner.longbox.ui.click
import com.guturner.longbox.ui.session.SignInScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class SignInScreenTest {

    @Test
    fun testASignInThatFailsSaysWhy() = runComposeUiTest {
        // Given: an account that isn't on the server's allow-list
        val sessions = object : SessionRepository {
            override val isSignedIn = MutableStateFlow(false)

            override suspend fun restoreSession(): Boolean = false

            override suspend fun signInWithGoogle(idToken: String): Result<Unit> = Result.Failure(ApplicationError.InvalidInput("Not invited: $idToken"))

            override suspend fun signOut() = Unit
        }
        val google = object : PlatformServices {
            override suspend fun requestGoogleIdToken(): String = "guy"

            override val scanner: ScannerContent? = null
        }
        val viewModel = SessionViewModel(sessions)
        setContent { CompositionLocalProvider(LocalPlatform provides google) { SignInScreen(viewModel) } }

        // When
        click("Sign in with Google")

        // Then
        awaitText("Not invited: guy").assertIsDisplayed()
    }
}
