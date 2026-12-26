package com.guturner.longbox.ui.navigation

/**
 * The hamburger menu, top to bottom, the same on every page (FEAT-53). An item that [startsGroup] has a separator
 * above it.
 */
internal enum class NavigationMenuItem(
    val label: String,
    val startsGroup: Boolean = false,
) {
    SHOW_ALL_COMICS("Show All Comics"),
    NEW_RELEASES("New Releases"),
    PULL_LIST("Pull List"),
    STORY_ARCS("Story Arcs"),
    TASKS("Tasks", startsGroup = true),
    API_MONITOR("API Monitor"),
    LOGS("Logs"),
    SIGN_OUT("Sign Out"),
}

/** An item only one page has, below the shared ones so those never move. */
internal data class PageMenuItem(
    val label: String,
    val onClick: () -> Unit,
)

/** Where the parts of the bar every page shares lead. */
internal data class NavigationActions(
    /** The previous page; null on the shelves, which have nothing behind them and so no back button. */
    val onBack: (() -> Unit)?,
    val onGoHome: () -> Unit,
    val onOpenSettings: () -> Unit,
    val onOpenMenuItem: (NavigationMenuItem) -> Unit,
)
