package com.guturner.longbox.ui

import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute

/** What the app's navigation buttons do (FIX-69). */
internal class LongboxNavigator(private val nav: NavController) {

    /** Back to the previous screen. Does nothing on the shelf, which has nothing behind it. */
    fun back() {
        // A double tap must not pop the shelf too and leave nothing on screen.
        if (nav.previousBackStackEntry != null) nav.popBackStack()
    }

    /** All the way home, to the shelf. */
    fun goHome() {
        nav.popBackStack(ContainersRoute, inclusive = false)
    }

    /** Whether [route], one without arguments, is the screen showing. */
    fun isShowing(route: Any): Boolean = nav.currentDestination?.hasRoute(route::class) == true

    /** Opens [route], one without arguments, on top of this screen; does nothing if it's the one showing (FEAT-53). */
    fun open(route: Any) {
        if (!isShowing(route)) nav.navigate(route)
    }

    /**
     * Opens a new library screen on top, so back returns to the screen it was opened from (FIX-74). It used to
     * go back to a library already open underneath, skipping the screens between and losing that library's container.
     */
    fun openLibrary() {
        nav.navigate(LibraryRoute)
    }
}
