package com.guturner.longbox.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

/**
 * Every search box in the app looks like this (FIX-78): a pill, like the containers on the shelves, with a
 * magnifying glass in front and a clear button once something is typed. The outline turns purple while selected.
 */
@Composable
internal fun SearchTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = clearButton(value.text.isNotEmpty(), onClear),
        singleLine = true,
        shape = SearchFieldShape,
        modifier = modifier.padding(top = SearchFieldTopMargin),
    )
}

/** [SearchTextField] for a plain string, for search boxes that only filter a list as they're typed in. */
@Composable
internal fun SearchTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = clearButton(value.isNotEmpty()) { onValueChange("") },
        singleLine = true,
        shape = SearchFieldShape,
        modifier = modifier.padding(top = SearchFieldTopMargin),
    )
}

private val SearchFieldShape = RoundedCornerShape(percent = 50)

/** A little room above every search box, so it doesn't sit tight under the bar or title above it. */
private val SearchFieldTopMargin = 4.dp

private fun clearButton(
    show: Boolean,
    onClear: () -> Unit,
): (@Composable () -> Unit)? = if (show) {
    { IconButton(onClick = onClear) { Icon(Icons.Filled.Close, contentDescription = "Clear search") } }
} else {
    null
}
