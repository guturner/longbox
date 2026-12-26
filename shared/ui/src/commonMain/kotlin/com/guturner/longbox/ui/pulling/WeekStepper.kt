package com.guturner.longbox.ui.pulling

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** Steps New Releases and the pull list a week back or on, from the middle of the bar (FEAT-53). */
@Composable
internal fun WeekStepper(
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row {
        TextButton(onClick = onPrevious) { Text("‹ Prev") }
        TextButton(onClick = onNext) { Text("Next ›") }
    }
}
