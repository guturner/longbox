package com.guturner.longbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * Window actions for platforms that hide the OS title bar and draw [WindowTitleBar] instead
 * (desktop). Platforms with no window of their own (Android, web) don't provide any.
 */
interface WindowControls {
    /** Read during composition, so backing it with Compose state keeps the maximize icon current. */
    val isMaximized: Boolean

    fun minimize()

    fun toggleMaximize()

    fun close()

    /** Wraps the empty part of the title bar; the desktop shell makes dragging it move the window. */
    @Composable
    fun DragArea(
        modifier: Modifier,
        content: @Composable () -> Unit,
    ) {
        Box(modifier) { content() }
    }
}

/**
 * Puts [WindowTitleBar] above [content] when the platform has [controls], so the window buttons get
 * a strip of their own instead of sitting on top of a screen's toolbar icons. Without controls
 * (Android, web) there is no title bar at all and [content] gets the whole space.
 */
@Composable
fun WindowFrame(
    controls: WindowControls?,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (controls != null) WindowTitleBar(controls)
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

/** The app's own title bar: a draggable strip with minimize, maximize/restore and close. */
@Composable
fun WindowTitleBar(
    controls: WindowControls,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().height(TITLE_BAR_HEIGHT).background(MaterialTheme.colorScheme.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        controls.DragArea(Modifier.weight(1f).fillMaxHeight()) { Spacer(Modifier.fillMaxSize()) }
        WindowButton(Icons.Filled.Remove, "Minimize", onClick = controls::minimize)
        WindowButton(
            icon = if (controls.isMaximized) Icons.Filled.FilterNone else Icons.Filled.CropSquare,
            description = if (controls.isMaximized) "Restore" else "Maximize",
            onClick = controls::toggleMaximize,
        )
        WindowButton(Icons.Filled.Close, "Close", onClick = controls::close, destructive = true)
    }
}

/** One title-bar button; [destructive] (close) turns red on hover, as on Windows. */
@Composable
private fun WindowButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    val background = when {
        !hovered -> Color.Transparent
        destructive -> colors.error
        else -> colors.onSurface.copy(alpha = 0.08f)
    }
    Box(
        Modifier
            .width(46.dp)
            .fillMaxHeight()
            .background(background)
            .hoverable(interactions)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = description,
            modifier = Modifier.size(16.dp),
            tint = if (hovered && destructive) colors.onError else colors.onSurface,
        )
    }
}

private val TITLE_BAR_HEIGHT = 32.dp
