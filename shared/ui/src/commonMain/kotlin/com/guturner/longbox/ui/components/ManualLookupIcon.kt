package com.guturner.longbox.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * A comic book's silhouette with a question mark cut out of it, for Manual UPC Lookup (FEAT-53). The corner box and
 * title bars cut out at the top make it a comic rather than a sheet of paper. Drawn in black and tinted by
 * [androidx.compose.material3.Icon], like [BarcodeIcon].
 */
val ManualLookupIcon: ImageVector by lazy {
    val cover = "M5 1.5 H19.5 A1 1 0 0 1 20.5 2.5 V21.5 A1 1 0 0 1 19.5 22.5 H5 A1.5 1.5 0 0 1 3.5 21 V3 A1.5 1.5 0 0 1 5 1.5 Z"
    val cornerBox = "M5.3 3.2 H8.3 V7 H5.3 Z"
    val titleBars = "M9.5 3.2 H18.8 V5 H9.5 Z M9.5 5.9 H16 V7 H9.5 Z"
    val questionMark = "M8.3 12.4 A3.75 3.75 0 1 1 13.1 15.98 V17.2 H10.9 V14.1 H12 A1.6 1.6 0 1 0 10.45 12.4 Z M10.9 18.4 H13.1 V20.6 H10.9 Z"
    ImageVector.Builder(name = "ManualLookup", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            pathData = addPathNodes("$cover $cornerBox $titleBars $questionMark"),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.Black),
        )
        .build()
}
