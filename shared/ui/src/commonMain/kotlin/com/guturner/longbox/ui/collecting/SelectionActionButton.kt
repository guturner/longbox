package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * What can be done to the selected comics (#129). A [repeatable] action becomes the button's current one once
 * picked, for doing the same to the next batch; Price Check (FEAT-42) looks at one comic, so it just runs.
 */
internal enum class SelectionAction(
    val menuLabel: String,
    val repeatable: Boolean = true,
) {
    MOVE("Move"),
    ADD_TO_STORY_ARC("Add To Story Arc"),
    PRICE_CHECK("Price Check", repeatable = false),
    ;

    /** The button's label while this action is the current one. */
    fun buttonLabel(count: Int): String = when (this) {
        MOVE -> "Move $count"
        ADD_TO_STORY_ARC -> "Add $count To Story Arc"
        PRICE_CHECK -> "Price Check"
    }
}

/**
 * The floating button shown while comics are selected: a split button whose main part runs the current action,
 * Move to start with, and whose arrow drops down every action in [actions]. Picking one runs it and makes it the
 * current action, so a second batch can be tagged with one tap. With a single action there's no arrow.
 *
 * A finished action lets go of its comics (FIX-94), and this button goes with them, so the screen keeps [picked] for
 * the next batch rather than the button.
 */
@Composable
internal fun SelectionActionButton(
    selectedCount: Int,
    actions: List<SelectionAction>,
    onAction: (SelectionAction) -> Unit,
    modifier: Modifier = Modifier,
    picked: MutableState<SelectionAction> = remember { mutableStateOf(actions.first()) },
) {
    // The actions on offer change with the selection (Price Check is for exactly one comic).
    val current = picked.value.takeIf { it in actions } ?: actions.first()
    var menuOpen by remember { mutableStateOf(false) }
    val container = FloatingActionButtonDefaults.containerColor

    Surface(
        modifier = modifier.height(56.dp),
        shape = FloatingActionButtonDefaults.extendedFabShape,
        color = container,
        contentColor = contentColorFor(container),
        shadowElevation = 6.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .clickable(role = Role.Button) { onAction(current) }
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(current.buttonLabel(selectedCount), style = MaterialTheme.typography.labelLarge)
            }
            if (actions.size > 1) {
                VerticalDivider(Modifier.height(32.dp), color = LocalContentColor.current.copy(alpha = 0.3f))
                Box {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .width(48.dp)
                            .clickable(role = Role.DropdownList) { menuOpen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose selection action")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        actions.forEach { action ->
                            DropdownMenuItem(
                                text = { Text(action.menuLabel) },
                                leadingIcon = {
                                    if (action == current) Icon(Icons.Filled.Check, contentDescription = null)
                                },
                                onClick = {
                                    menuOpen = false
                                    if (action.repeatable) picked.value = action
                                    onAction(action)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
