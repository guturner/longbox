package com.guturner.longbox.ui.scanning

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat

/** As the digits are counted on the cover: the main code, plus the small add-on. */
internal val ComicBookBarcodeFormat.label: String
    get() = when (this) {
        ComicBookBarcodeFormat.UPC_WITH_5_DIGIT_ADD_ON -> "12 + 5"
        ComicBookBarcodeFormat.UPC_WITH_2_DIGIT_ADD_ON -> "12 + 2"
    }

/** Which books each format is for, shown under its label in the menu. */
internal val ComicBookBarcodeFormat.description: String
    get() = when (this) {
        ComicBookBarcodeFormat.UPC_WITH_5_DIGIT_ADD_ON -> "Direct market, most comics"
        ComicBookBarcodeFormat.UPC_WITH_2_DIGIT_ADD_ON -> "1970s–80s newsstand, such as Marvel"
    }

/**
 * Picks which barcode the camera waits for (FIX-101), on every screen with the comic scanner. Each opening of the
 * scanner starts at [ComicBookBarcodeFormat.DEFAULT].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BarcodeFormatPicker(
    format: ComicBookBarcodeFormat,
    onFormat: (ComicBookBarcodeFormat) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = format.label,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Barcode format") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ComicBookBarcodeFormat.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text("${option.label} · ${option.description}") },
                    onClick = {
                        onFormat(option)
                        expanded = false
                    },
                )
            }
        }
    }
}
