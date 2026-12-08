package com.guturner.longbox.ui.sorting

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.guturner.longbox.presentation.sorting.states.SearchState
import com.guturner.longbox.ui.components.BarcodeIcon

/** How faded a container without matches is while searching (FEAT-35). */
internal const val DIMMED_ALPHA = 0.35f

/**
 * The search bar above the shelves (FEAT-35): the query, a small scan button beside it, look-ahead
 * suggestions while it has focus, and a line saying where the matches are.
 */
@Composable
internal fun ShelfSearchBar(
    /** The query when the shelves open, e.g. "barcode = …" after a scan; typing is kept here from then on. */
    initialText: String,
    search: SearchState,
    onTextChange: (String) -> Unit,
    onScan: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // Whether focus is anywhere in the bar: the text field or a suggestion. Not just the text field, because on
    // desktop and web pressing a suggestion with the mouse moves focus onto it, and the suggestions vanished
    // under the pointer before the click landed (FIX-77).
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // Backing out of the keyboard on a phone deselects the search bar, as tapping elsewhere does on a computer.
    val keyboardShowing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var keyboardWasShowing by remember { mutableStateOf(false) }
    LaunchedEffect(keyboardShowing) {
        if (keyboardWasShowing && !keyboardShowing) focusManager.clearFocus()
        keyboardWasShowing = keyboardShowing
    }
    // Typing is kept here rather than read back from the view model, whose state lags a keystroke behind and
    // would move the cursor. A picked suggestion or a clear puts the cursor at the end, ready to keep typing.
    var field by remember { mutableStateOf(TextFieldValue(initialText, TextRange(initialText.length))) }
    val setText: (String) -> Unit = { text ->
        field = TextFieldValue(text, TextRange(text.length))
        onTextChange(text)
    }
    val fieldFocus = remember { FocusRequester() }
    val suggestions = if (focused) search.suggestions else emptyList()
    val chipFocus = remember(suggestions.size) { List(suggestions.size) { FocusRequester() } }
    // Picking a suggestion (or clearing) sets the query and goes back to typing, by mouse, tap or keyboard alike.
    val pick: (String) -> Unit = { text ->
        setText(text)
        fieldFocus.requestFocus()
    }

    Column(
        modifier
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .onFocusChanged { focused = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = field,
                onValueChange = {
                    field = it
                    onTextChange(it.text)
                },
                placeholder = { Text("Type to search") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = if (field.text.isNotEmpty()) {
                    { IconButton(onClick = { pick("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") } }
                } else {
                    null
                },
                singleLine = true,
                // A pill, like the containers below it; the outline turns purple while it's selected.
                shape = RoundedCornerShape(percent = 50),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(fieldFocus)
                    // Tab goes from the query to the first suggestion, past the clear and scan buttons…
                    .focusProperties { next = chipFocus.firstOrNull() ?: FocusRequester.Default }
                    // …and so does the down arrow, which a one-line field has no use for.
                    .onPreviewKeyEvent { event ->
                        val first = chipFocus.firstOrNull()
                        if (first != null && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                            first.requestFocus()
                            true
                        } else {
                            false
                        }
                    },
            )
            if (onScan != null) {
                IconButton(onClick = onScan) { Icon(BarcodeIcon, contentDescription = "Scan to search") }
            }
        }

        // Only while the bar is selected: deselected, and empty, there's nothing to complete.
        if (suggestions.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                suggestions.forEachIndexed { i, suggestion ->
                    SuggestionChip(
                        onClick = { pick(suggestion.text) },
                        label = { Text(suggestion.label) },
                        modifier = Modifier
                            .focusRequester(chipFocus[i])
                            // Shift+Tab from the first suggestion goes back to the query, not the scan button.
                            .focusProperties { if (i == 0) previous = fieldFocus }
                            .onPreviewKeyEvent { event -> event.type == KeyEventType.KeyDown && moveAmongSuggestions(event.key, i, chipFocus, fieldFocus) },
                    )
                }
            }
        }

        val summary = searchSummary(search)
        if (summary != null) {
            Text(
                summary,
                style = MaterialTheme.typography.labelMedium,
                color = if (search.problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/**
 * Arrow keys among the suggestions: right and left step through them, left from the first or up goes back to the
 * query, and so does Escape. Returns whether [key] was one of these.
 */
private fun moveAmongSuggestions(
    key: Key,
    index: Int,
    chips: List<FocusRequester>,
    field: FocusRequester,
): Boolean {
    val target = when (key) {
        Key.DirectionRight -> chips.getOrNull(index + 1) ?: return true
        Key.DirectionLeft -> chips.getOrNull(index - 1) ?: field
        Key.DirectionUp, Key.Escape -> field
        else -> return false
    }
    target.requestFocus()
    return true
}

/** "12 comics in 3 containers · 2 not in a container", a problem with the query, or null when not searching. */
internal fun searchSummary(search: SearchState): String? {
    search.problem?.let { return it }
    val result = search.result ?: return null
    if (result.matchCount == 0) return "No comics match"
    val comics = if (result.matchCount == 1) "1 comic" else "${result.matchCount} comics"
    val boxes = result.containerIds.size
    val where = when (boxes) {
        0 -> null
        1 -> "in 1 container"
        else -> "in $boxes containers"
    }
    val loose = result.unsortedCount.takeIf { it > 0 }?.let { "$it not in a container" }
    return listOfNotNull("$comics ${where.orEmpty()}".trim(), loose).joinToString(" · ")
}

/** Leaves a container in full colour when [highlighted], or fades it to grey (FEAT-35). */
internal fun Modifier.searchDimmed(highlighted: Boolean): Modifier = if (highlighted) {
    this
} else {
    graphicsLayer {
        alpha = DIMMED_ALPHA
        // Drawn offscreen so the saturation blend below greys this container only.
        compositingStrategy = CompositingStrategy.Offscreen
    }.drawWithContent {
        drawContent()
        drawRect(Color.Gray, blendMode = BlendMode.Saturation)
    }
}
