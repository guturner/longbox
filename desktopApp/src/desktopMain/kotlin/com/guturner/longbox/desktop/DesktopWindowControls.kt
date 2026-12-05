package com.guturner.longbox.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import com.guturner.longbox.ui.components.WindowControls

/**
 * Title-bar controls for the undecorated desktop window, backed by its [WindowState].
 * [dragArea] is the window's draggable-area wrapper (WindowDraggableArea), which only exists inside
 * the window's own scope, so the shell passes it in.
 */
internal class DesktopWindowControls(
    private val state: WindowState,
    private val onClose: () -> Unit,
    private val dragArea: @Composable (Modifier, @Composable () -> Unit) -> Unit,
) : WindowControls {
    override val isMaximized: Boolean
        get() = state.placement == WindowPlacement.Maximized

    override fun minimize() {
        state.isMinimized = true
    }

    override fun toggleMaximize() {
        state.placement = if (isMaximized) WindowPlacement.Floating else WindowPlacement.Maximized
    }

    override fun close() = onClose()

    @Composable
    override fun DragArea(
        modifier: Modifier,
        content: @Composable () -> Unit,
    ) = dragArea(modifier, content)
}
