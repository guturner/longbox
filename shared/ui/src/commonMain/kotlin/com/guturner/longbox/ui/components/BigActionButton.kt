package com.guturner.longbox.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp

/** The big floating buttons, 10% under Material's 96dp large FAB so they cover less of the page (FIX-96). */
internal val BigActionButtonSize = 86.dp

/** The icons shrink with their buttons, from 48dp (FIX-96). */
internal val BigActionIconSize = 43.dp

/** One of the big floating buttons, in the theme's purple unless told otherwise. */
@Composable
internal fun BigActionButton(
    icon: Painter,
    description: String,
    onClick: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = contentColorFor(containerColor),
) {
    LargeFloatingActionButton(
        onClick = onClick,
        modifier = Modifier.size(BigActionButtonSize),
        containerColor = containerColor,
        contentColor = contentColor,
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(BigActionIconSize))
    }
}

/** The barcode, in the containers and on the pull list. */
@Composable
internal fun ScanButton(onClick: () -> Unit) {
    BigActionButton(rememberVectorPainter(BarcodeIcon), "Scan", onClick)
}
