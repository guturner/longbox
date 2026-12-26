package com.guturner.longbox.ui.collecting

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** What the one button on a phone does when tapped (FEAT-53). */
internal enum class SortOrFilter(
    val label: String,
    val icon: ImageVector,
) {
    SORT("Sort", Icons.Filled.Sort),
    FILTER("Filter", Icons.Filled.FilterList),
}

/**
 * The library's Sort and Filter buttons: side by side, or [isStacked] into one on a phone, where the bar has no room
 * for both (FEAT-53). The one button does what [current] says; long-pressing it, or tapping its thin arrow, offers
 * both, and picking one does it and leaves the button on it, as the selection's button does.
 *
 * The dot for [hasActiveFilters] shows whichever the button is on. [filterMenu] drops down from the filter button.
 */
@Composable
internal fun SortAndFilterButtons(
    isStacked: Boolean,
    current: MutableState<SortOrFilter>,
    hasActiveFilters: Boolean,
    onSort: () -> Unit,
    onFilter: () -> Unit,
    filterMenu: @Composable () -> Unit,
) {
    val run: (SortOrFilter) -> Unit = { if (it == SortOrFilter.SORT) onSort() else onFilter() }
    if (isStacked) {
        Box {
            StackedButton(current, run)
            if (hasActiveFilters) ActiveFiltersDot(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = ARROW_WIDTH))
            filterMenu()
        }
    } else {
        Row {
            IconButton(onClick = onSort) { Icon(SortOrFilter.SORT.icon, contentDescription = SortOrFilter.SORT.label) }
            Box {
                IconButton(onClick = onFilter) { Icon(SortOrFilter.FILTER.icon, contentDescription = SortOrFilter.FILTER.label) }
                if (hasActiveFilters) ActiveFiltersDot(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp))
                filterMenu()
            }
        }
    }
}

@Composable
private fun ActiveFiltersDot(modifier: Modifier) {
    Badge(modifier) {}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StackedButton(
    current: MutableState<SortOrFilter>,
    onRun: (SortOrFilter) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(width = 36.dp, height = 40.dp)
                .clip(CircleShape)
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = CHOOSE,
                    onLongClick = { choosing = true },
                    onClick = { onRun(current.value) },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(current.value.icon, contentDescription = current.value.label)
        }
        Box(
            Modifier.width(ARROW_WIDTH).height(40.dp).clickable(role = Role.DropdownList) { choosing = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.ArrowDropDown, contentDescription = CHOOSE, modifier = Modifier.requiredSize(18.dp))
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                SortOrFilter.entries.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(choice.label) },
                        leadingIcon = { Icon(choice.icon, contentDescription = null) },
                        trailingIcon = { if (choice == current.value) Icon(Icons.Filled.Check, contentDescription = null) },
                        onClick = {
                            choosing = false
                            current.value = choice
                            onRun(choice)
                        },
                    )
                }
            }
        }
    }
}

private const val CHOOSE = "Choose Sort or Filter"

private val ARROW_WIDTH = 14.dp
