package com.guturner.longbox.ui.navigation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.guturner.longbox.ui.LocalPlatform
import com.guturner.longbox.ui.components.RainbowStripe
import longbox.shared.ui.generated.resources.Res
import longbox.shared.ui.generated.resources.longbox_logo
import org.jetbrains.compose.resources.painterResource

/** The bar's height on a computer (FEAT-53), and the logo's in it. */
internal val NavigationBarHeight = 80.dp
internal val NavigationLogoSize = 56.dp

/** On Android, and in a window as narrow as a phone. */
internal val CompactNavigationBarHeight = 64.dp
internal val CompactNavigationLogoSize = 40.dp

/** Narrower than this, the bar is a phone's: its buttons stand closer, and what goes in the middle gets its own row. */
internal val SingleRowMinWidth = 700.dp

private val CENTER_ROW_HEIGHT = 48.dp

/** How wide a button is on a narrow bar, from 48dp, to leave the title some room. */
private val NARROW_BUTTON_WIDTH = 40.dp

/**
 * The bar at the top of every page (FEAT-53): the logo, which goes to the shelves, the back button, the title, the
 * page's own [actions], the settings cog and the menu, over the rainbow. [center] sits in the middle of the bar.
 *
 * On a phone the icons stay in the one row and the title is cut short to fit; only [center] goes in a second row.
 * Both are told whether the bar is that narrow, to lay themselves out to suit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LongboxNavigationBar(
    title: String,
    navigation: NavigationActions,
    /** After the title on a wide bar, under it on a narrow one. */
    subtitle: String? = null,
    /** Shows a long title smaller on a narrow bar. */
    shrinksTitle: Boolean = false,
    /** Whether the menu is open, for a page that needs to know. */
    menuOpen: MutableState<Boolean> = remember { mutableStateOf(false) },
    /** The page's own menu items, below the shared ones. */
    pageMenuItems: List<PageMenuItem> = emptyList(),
    center: (@Composable (isNarrow: Boolean) -> Unit)? = null,
    actions: @Composable RowScope.(isNarrow: Boolean) -> Unit = {},
) {
    val isCompactLayout = LocalPlatform.current.isCompactLayout
    Column(Modifier.background(MaterialTheme.colorScheme.surface).windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val isNarrow = maxWidth < SingleRowMinWidth
                val isCompact = isCompactLayout || isNarrow
                val buttonSize = if (isNarrow) NARROW_BUTTON_WIDTH else LocalMinimumInteractiveComponentSize.current
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides buttonSize) {
                    Column {
                        BarRow(
                            height = if (isCompact) CompactNavigationBarHeight else NavigationBarHeight,
                            start = {
                                LogoButton(if (isCompact) CompactNavigationLogoSize else NavigationLogoSize, navigation.onGoHome)
                                navigation.onBack?.let { BackButton(it) }
                            },
                            title = { BarTitle(title, subtitle, isNarrow, shrinksTitle) },
                            center = { if (!isNarrow) center?.invoke(false) },
                            end = {
                                actions(isNarrow)
                                IconButton(onClick = navigation.onOpenSettings) {
                                    Icon(Icons.Filled.Settings, contentDescription = "Settings")
                                }
                                MenuButton(menuOpen, pageMenuItems, navigation.onOpenMenuItem)
                            },
                        )
                        if (isNarrow && center != null) {
                            BarRow(height = CENTER_ROW_HEIGHT, center = { center(true) })
                        }
                    }
                }
            }
        }
        RainbowStripe()
    }
}

/** Refresh for a page's bar, turning into a spinner while [isRefreshing]. */
@Composable
internal fun RefreshButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    isRefreshing: Boolean = false,
) {
    IconButton(onClick = onClick, enabled = enabled && !isRefreshing) {
        if (isRefreshing) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
        }
    }
}

/**
 * One row of the bar. [center] is in the middle of the whole row, not of what the others leave, and moves over only
 * when a side needs the room; the title gives way last, cut short.
 */
@Composable
private fun BarRow(
    height: Dp,
    start: @Composable RowScope.() -> Unit = {},
    title: @Composable () -> Unit = {},
    center: @Composable () -> Unit = {},
    end: @Composable RowScope.() -> Unit = {},
) {
    Layout(
        modifier = Modifier.fillMaxWidth().height(height).padding(horizontal = 4.dp),
        contents = listOf(
            { Row(verticalAlignment = Alignment.CenterVertically, content = start) },
            { Box { title() } },
            { Box { center() } },
            { Row(verticalAlignment = Alignment.CenterVertically, content = end) },
        ),
    ) { (starts, titles, centers, ends), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val startPart = starts.single().measure(loose)
        val endPart = ends.single().measure(loose)
        val centerPart = centers.single().measure(loose)
        val titleRoom = (constraints.maxWidth - startPart.width - centerPart.width - endPart.width).coerceAtLeast(0)
        val titlePart = titles.single().measure(loose.copy(maxWidth = titleRoom))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val endX = constraints.maxWidth - endPart.width
            val centerX = ((constraints.maxWidth - centerPart.width) / 2)
                .coerceAtMost(endX - centerPart.width)
                .coerceAtLeast(startPart.width + titlePart.width)
            listOf(startPart to 0, titlePart to startPart.width, centerPart to centerX, endPart to endX).forEach { (part, x) ->
                part.placeRelative(x, (constraints.maxHeight - part.height) / 2)
            }
        }
    }
}

@Composable
private fun BarTitle(
    title: String,
    subtitle: String?,
    isNarrow: Boolean,
    shrinksTitle: Boolean,
) {
    val typography = MaterialTheme.typography
    Column(Modifier.padding(horizontal = if (isNarrow) 4.dp else 8.dp)) {
        when {
            subtitle == null -> TitleLine(title, if (isNarrow && shrinksTitle) typography.titleMedium else typography.titleLarge)

            isNarrow -> {
                TitleLine(title, typography.titleMedium)
                TitleLine(subtitle, typography.labelMedium)
            }

            else -> TitleLine("$title · $subtitle", typography.titleLarge)
        }
    }
}

@Composable
private fun TitleLine(
    text: String,
    style: TextStyle,
) {
    Text(text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The app's logo, which goes home, to the shelves. */
@Composable
private fun LogoButton(
    size: Dp,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(size + 8.dp)) {
        Image(painterResource(Res.drawable.longbox_logo), contentDescription = "Home", modifier = Modifier.size(size))
    }
}

@Composable
private fun BackButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}

/** The menu button, in a Box with its menu so the menu drops down from it. */
@Composable
private fun MenuButton(
    menuOpen: MutableState<Boolean>,
    pageItems: List<PageMenuItem>,
    onOpen: (NavigationMenuItem) -> Unit,
) {
    val pick: (() -> Unit) -> Unit = { action ->
        menuOpen.value = false
        action()
    }
    Box {
        IconButton(onClick = { menuOpen.value = true }) {
            Icon(Icons.Filled.Menu, contentDescription = "Menu")
        }
        DropdownMenu(expanded = menuOpen.value, onDismissRequest = { menuOpen.value = false }) {
            NavigationMenuItem.entries.forEach { item ->
                if (item.startsGroup) HorizontalDivider()
                DropdownMenuItem(text = { Text(item.label) }, onClick = { pick { onOpen(item) } })
            }
            if (pageItems.isNotEmpty()) HorizontalDivider()
            pageItems.forEach { item ->
                DropdownMenuItem(text = { Text(item.label) }, onClick = { pick(item.onClick) })
            }
        }
    }
}
