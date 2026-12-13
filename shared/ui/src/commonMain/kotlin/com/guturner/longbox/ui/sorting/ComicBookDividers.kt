package com.guturner.longbox.ui.sorting

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.common.ComicBookDividerId
import com.guturner.longbox.domain.sorting.constants.ComicBookDividerColor
import com.guturner.longbox.domain.sorting.entities.ComicBookDivider
import com.guturner.longbox.domain.sorting.entities.ComicBookDividerDraft
import longbox.shared.ui.generated.resources.Res
import longbox.shared.ui.generated.resources.comic_book_divider_black
import longbox.shared.ui.generated.resources.comic_book_divider_blue
import longbox.shared.ui.generated.resources.comic_book_divider_green
import longbox.shared.ui.generated.resources.comic_book_divider_pink
import longbox.shared.ui.generated.resources.comic_book_divider_purple
import longbox.shared.ui.generated.resources.comic_book_divider_yellow
import longbox.shared.ui.generated.resources.scribble_marker
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.painterResource

/** The divider artwork's width over its height (783 × 1174). */
internal const val DIVIDER_ASPECT_RATIO = 783f / 1174f

/** Where the tab's label is on the artwork, as fractions of its width and height: left, top, width, height. */
private const val TAB_LEFT = 20f / 783f
private const val TAB_TOP = 22f / 1174f
private const val TAB_WIDTH = 333f / 783f
private const val TAB_HEIGHT = 65f / 1174f

/** The artwork for a divider of [color] (FEAT-47). */
internal fun dividerArtwork(color: ComicBookDividerColor): DrawableResource = when (color) {
    ComicBookDividerColor.PINK -> Res.drawable.comic_book_divider_pink
    ComicBookDividerColor.GREEN -> Res.drawable.comic_book_divider_green
    ComicBookDividerColor.YELLOW -> Res.drawable.comic_book_divider_yellow
    ComicBookDividerColor.BLUE -> Res.drawable.comic_book_divider_blue
    ComicBookDividerColor.PURPLE -> Res.drawable.comic_book_divider_purple
    ComicBookDividerColor.BLACK -> Res.drawable.comic_book_divider_black
}

/** Each colour as the artwork has it, for the colour picker's swatches. */
internal fun dividerSwatch(color: ComicBookDividerColor): Color = when (color) {
    ComicBookDividerColor.PINK -> Color(0xFFD869A2)
    ComicBookDividerColor.GREEN -> Color(0xFF6AC8A8)
    ComicBookDividerColor.YELLOW -> Color(0xFFECA448)
    ComicBookDividerColor.BLUE -> Color(0xFF5188F7)
    ComicBookDividerColor.PURPLE -> Color(0xFF735DED)
    ComicBookDividerColor.BLACK -> Color(0xFF1B1A1E)
}

/** What a screen reader says for a divider. */
internal fun dividerDescription(divider: ComicBookDivider): String = divider.title.takeIf { it.isNotEmpty() }?.let { "Divider: $it" } ?: "Divider"

/** The handwritten black-marker lettering on a divider's tab. */
@Composable
private fun markerFont(): FontFamily = FontFamily(Font(Res.font.scribble_marker))

/**
 * A divider as it stands in the box (FEAT-47): its artwork in its colour, the title handwritten on the tab in black
 * marker. Keeps the artwork's shape, centred in the space it's given.
 */
@Composable
internal fun ComicBookDividerCover(
    divider: ComicBookDivider,
    modifier: Modifier = Modifier,
) {
    Box(modifier.clearAndSetSemantics { contentDescription = dividerDescription(divider) }, contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.aspectRatio(DIVIDER_ASPECT_RATIO)) {
            Image(
                painterResource(dividerArtwork(divider.color)),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
            if (divider.title.isNotEmpty()) {
                val tabWidth = maxWidth * TAB_WIDTH
                val tabHeight = maxHeight * TAB_HEIGHT
                // Sized to the tab: 12 letters of marker fill it about edge to edge.
                val fontSize = with(LocalDensity.current) { minOf(tabHeight * 0.72f, tabWidth / 7.5f).toSp() }
                Box(
                    Modifier
                        .offset(x = maxWidth * TAB_LEFT, y = maxHeight * TAB_TOP)
                        .size(tabWidth, tabHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        divider.title,
                        color = Color.Black,
                        fontFamily = markerFont(),
                        fontSize = fontSize,
                        lineHeight = fontSize,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** A row of the divider colours, the chosen one ringed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DividerColorPicker(
    selected: ComicBookDividerColor,
    onSelect: (ComicBookDividerColor) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ComicBookDividerColor.entries.forEach { color ->
            val isSelected = color == selected
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(dividerSwatch(color))
                    .border(
                        if (isSelected) 3.dp else 1.dp,
                        if (isSelected) MaterialTheme.colorScheme.onSurface else Color.Black.copy(alpha = 0.2f),
                        CircleShape,
                    )
                    .clickable { onSelect(color) }
                    .semantics { contentDescription = color.name.lowercase() + if (isSelected) ", chosen" else "" },
            )
        }
    }
}

/**
 * Adds a divider, or changes one ([divider] set), which can also be taken out (FEAT-47): an optional title of up to
 * [ComicBookDividerDraft.MAX_TITLE_LENGTH] letters, and a colour.
 */
@Composable
internal fun ComicBookDividerDialog(
    divider: ComicBookDivider?,
    onSave: (ComicBookDividerDraft) -> Unit,
    onRemove: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var title by remember(divider) { mutableStateOf(divider?.title.orEmpty()) }
    var color by remember(divider) { mutableStateOf(divider?.color ?: ComicBookDividerColor.BLACK) }
    val draft = ComicBookDividerDraft(title, color)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (divider == null) "Add divider" else "Edit divider") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // What it'll look like, as it's typed.
                val preview = draft.trimmed().let { ComicBookDivider(divider?.id ?: PREVIEW_ID, it.title, it.color, position = 0) }
                ComicBookDividerCover(preview, Modifier.fillMaxWidth().height(160.dp))
                OutlinedTextField(
                    value = title,
                    // Typing stops at the limit rather than showing an error for a letter too many.
                    onValueChange = { title = it.take(ComicBookDividerDraft.MAX_TITLE_LENGTH) },
                    singleLine = true,
                    label = { Text("Title (optional)") },
                    supportingText = { Text("${title.length}/${ComicBookDividerDraft.MAX_TITLE_LENGTH}") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Colour", style = MaterialTheme.typography.labelLarge)
                DividerColorPicker(color) { color = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft.trimmed()) }, enabled = draft.problem == null) { Text(if (divider == null) "Add" else "Save") }
        },
        dismissButton = {
            Row {
                onRemove?.let { remove -> TextButton(onClick = remove) { Text("Remove", color = MaterialTheme.colorScheme.error) } }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** The id the dialog's preview goes by; it's never saved. */
private val PREVIEW_ID = ComicBookDividerId("preview")
