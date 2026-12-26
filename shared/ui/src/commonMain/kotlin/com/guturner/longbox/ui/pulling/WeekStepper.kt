package com.guturner.longbox.ui.pulling

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/** Steps New Releases and the pull list a week back or on, from the middle of the bar (FEAT-53). */
@Composable
internal fun WeekStepper(
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    /** On a phone, where they have a row to themselves, they stand further apart. */
    isNarrow: Boolean = false,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 32.dp else 0.dp)) {
        TextButton(onClick = onPrevious) { Text("‹ Prev") }
        TextButton(onClick = onNext) { Text("Next ›") }
    }
}
