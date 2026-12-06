package com.guturner.longbox.ui

import androidx.navigation.NavController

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

    /** To the library list, going back to it if it's already open underneath. */
    fun showLibrary() {
        if (!nav.popBackStack(LibraryRoute, inclusive = false)) {
            nav.navigate(LibraryRoute) { launchSingleTop = true }
        }
    }
}
