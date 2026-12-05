package com.guturner.longbox.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.guturner.longbox.ui.ThemeMode
import com.guturner.longbox.ui.components.CoverSize

/** App-wide settings: cover size and theme (FEAT-13). */
@Composable
internal fun AppSettingsDialog(
    coverSize: CoverSize,
    themeMode: ThemeMode,
    onCoverSizeChange: (CoverSize) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Cover size", style = MaterialTheme.typography.labelMedium)
                CoverSize.entries.forEach { size ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onCoverSizeChange(size) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = coverSize == size, onClick = { onCoverSizeChange(size) })
                        Text(size.label, Modifier.padding(start = 4.dp))
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text("Theme", style = MaterialTheme.typography.labelMedium)
                ThemeMode.entries.forEach { mode ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onThemeModeChange(mode) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = themeMode == mode, onClick = { onThemeModeChange(mode) })
                        Text(mode.label, Modifier.padding(start = 4.dp))
                    }
                }
            }
        },
    )
}
