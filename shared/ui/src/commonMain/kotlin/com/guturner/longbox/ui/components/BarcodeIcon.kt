package com.guturner.longbox.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * A barcode, for the scan buttons (FEAT-35). Material's icon set has QR codes but no plain barcode. Drawn in
 * black and tinted by [androidx.compose.material3.Icon] like any other icon.
 */
val BarcodeIcon: ImageVector by lazy {
    // Bars of varying width across a 24×24 box, x-position to width, with the usual quiet margin.
    val bars = listOf(2f to 1.5f, 4.5f to 1f, 6.5f to 2f, 9.5f to 1f, 11.5f to 1.5f, 14f to 1f, 16f to 2f, 19f to 1f, 21f to 1f)
    ImageVector.Builder(name = "Barcode", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        bars.forEach { (x, w) ->
            path(fill = SolidColor(Color.Black)) {
                moveTo(x, 4f)
                lineTo(x + w, 4f)
                lineTo(x + w, 20f)
                lineTo(x, 20f)
                close()
            }
        }
    }.build()
}
