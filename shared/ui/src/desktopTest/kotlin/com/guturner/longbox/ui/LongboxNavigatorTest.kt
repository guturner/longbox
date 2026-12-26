package com.guturner.longbox.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.guturner.longbox.ui.collecting.ComicDetailOrigin
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class LongboxNavigatorTest {

    private lateinit var nav: NavHostController
    private lateinit var navigator: LongboxNavigator

    private val viewModelStoreOwner = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    /** The app's screens, each standing in for the real one. */
    private fun ComposeUiTest.openApp() {
        setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides viewModelStoreOwner) {
                nav = rememberNavController()
                navigator = LongboxNavigator(nav)
                NavHost(nav, startDestination = ContainersRoute) {
                    composable<ContainersRoute> { Text("Shelf") }
                    composable<LibraryRoute> { Text("Library") }
                    composable<ComicRoute> { Text("Comic") }
                    composable<CreatorRoute> { Text("Creator") }
                    composable<ReleasesRoute> { Text("Releases") }
                    composable<PullListRoute> { Text("Pull list") }
                    composable<StoryArcsRoute> { Text("Story arcs") }
                }
            }
        }
    }

    private fun ComposeUiTest.open(vararg routes: Any) = runOnIdle { routes.forEach { nav.navigate(it) } }

    /** The screen showing, and the one back would go to (none on the shelf). */
    private fun ComposeUiTest.screens(): Pair<String?, String?> = runOnIdle { nameOf(nav.currentBackStackEntry) to nameOf(nav.previousBackStackEntry) }

    private fun nameOf(entry: NavBackStackEntry?): String? = entry?.destination?.route?.substringAfterLast('.')?.substringBefore('/')

    @Test
    fun testTheMenuOpensAPageOnTopOfTheOneShowing() = runComposeUiTest {
        // Given
        openApp()
        open(ReleasesRoute)

        // When
        runOnIdle { navigator.open(PullListRoute) }

        // Then: back returns to where it was opened
        assertEquals<Pair<String?, String?>>("PullListRoute" to "ReleasesRoute", screens())
    }

    @Test
    fun testTheMenuDoesNothingForThePageShowing() = runComposeUiTest {
        // Given
        openApp()
        open(PullListRoute)

        // When
        runOnIdle { navigator.open(PullListRoute) }

        // Then
        assertEquals<Pair<String?, String?>>("PullListRoute" to "ContainersRoute", screens())
    }

    @Test
    fun testHomeGoesToTheShelfFromDeepInTheLibrary() = runComposeUiTest {
        // Given
        openApp()
        open(LibraryRoute, ComicRoute(1), CreatorRoute(2))

        // When
        runOnIdle { navigator.goHome() }

        // Then
        assertEquals<Pair<String?, String?>>("ContainersRoute" to null, screens())
    }

    @Test
    fun testHomeGoesToTheShelfFromAScreenOpenedOnTheShelf() = runComposeUiTest {
        // Given: the library was never opened, which used to leave home doing nothing
        openApp()
        open(PullListRoute)

        // When
        runOnIdle { navigator.goHome() }

        // Then
        assertEquals<Pair<String?, String?>>("ContainersRoute" to null, screens())
    }

    @Test
    fun testBackGoesToThePreviousScreen() = runComposeUiTest {
        // Given
        openApp()
        open(LibraryRoute, ComicRoute(1), CreatorRoute(2))

        // When
        runOnIdle { navigator.back() }

        // Then
        assertEquals<Pair<String?, String?>>("ComicRoute" to "LibraryRoute", screens())
    }

    @Test
    fun testBackOnTheShelfStaysThere() = runComposeUiTest {
        // Given
        openApp()

        // When: a double tap on back from one screen down
        open(ReleasesRoute)
        runOnIdle {
            navigator.back()
            navigator.back()
        }

        // Then
        assertEquals<Pair<String?, String?>>("ContainersRoute" to null, screens())
    }

    @Test
    fun testOpenLibraryOpensANewLibraryOnTop() = runComposeUiTest {
        // Given: a library is already open underneath
        openApp()
        open(LibraryRoute, ComicRoute(1), CreatorRoute(2))

        // When
        runOnIdle { navigator.openLibrary() }

        // Then: back goes to the creator, not past it
        assertEquals<Pair<String?, String?>>("LibraryRoute" to "CreatorRoute", screens())
    }

    @Test
    fun testOpenLibraryOpensTheLibraryWhenItIsNotOpen() = runComposeUiTest {
        // Given
        openApp()
        open(ReleasesRoute)

        // When
        runOnIdle { navigator.openLibrary() }

        // Then
        assertEquals<Pair<String?, String?>>("LibraryRoute" to "ReleasesRoute", screens())
    }

    @Test
    fun testBackFromAnArcGoesBackOneScreenAtATime() = runComposeUiTest {
        // Given: shelf → all comics → story arcs → one arc's comics (FIX-74)
        openApp()
        open(LibraryRoute, StoryArcsRoute)
        runOnIdle { navigator.openLibrary() }

        // When
        runOnIdle { navigator.back() }

        // Then
        assertEquals<Pair<String?, String?>>("StoryArcsRoute" to "LibraryRoute", screens())

        // When
        runOnIdle { navigator.back() }

        // Then
        assertEquals<Pair<String?, String?>>("LibraryRoute" to "ContainersRoute", screens())
    }

    @Test
    fun testBackFromAComicOpenedOnThePullListReturnsThere() = runComposeUiTest {
        // Given: a comic opened from the pull list (FEAT-34)
        openApp()
        open(PullListRoute, ComicRoute(1, ComicDetailOrigin.PULL_LIST.name))

        // When
        runOnIdle { navigator.back() }

        // Then
        assertEquals<Pair<String?, String?>>("PullListRoute" to "ContainersRoute", screens())
    }
}
