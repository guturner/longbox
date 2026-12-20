package com.guturner.longbox.ui.sorting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import com.guturner.longbox.ui.QrLabelOutput
import com.guturner.longbox.ui.QrLabelOutputKind
import com.guturner.longbox.ui.QrLabelOutputResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The size a label is rendered at to save or print: sharper than the on-screen preview. */
internal const val QR_LABEL_OUTPUT_PX = 1024

/**
 * Saves or prints a container's QR label, whichever [output] does (FIX-79). [render] draws the label as it's set
 * up in the dialog, at full size; it runs off the main thread.
 */
@Composable
internal fun QrLabelOutputButton(
    output: QrLabelOutput,
    fileName: String,
    render: () -> ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
            enabled = !busy,
            onClick = {
                busy = true
                message = null
                scope.launch {
                    val label = withContext(Dispatchers.Default) { render() }
                    val result = if (label == null) QrLabelOutputResult.FAILED else output.output(label, fileName)
                    message = result.message(output.kind)
                    busy = false
                }
            },
        ) {
            Icon(
                if (output.kind == QrLabelOutputKind.PRINT) Icons.Filled.Print else Icons.Filled.Download,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(output.kind.buttonText())
        }
        message?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun QrLabelOutputKind.buttonText(): String = when (this) {
    QrLabelOutputKind.SAVE -> "Save label"
    QrLabelOutputKind.PRINT -> "Print label"
}

/** What to tell the user once the label is handed off; nothing when they backed out. */
internal fun QrLabelOutputResult.message(kind: QrLabelOutputKind): String? = when (this) {
    QrLabelOutputResult.DONE -> if (kind == QrLabelOutputKind.PRINT) "Label sent to the printer" else "Label saved"
    QrLabelOutputResult.FAILED -> if (kind == QrLabelOutputKind.PRINT) "Couldn't print the label" else "Couldn't save the label"
    QrLabelOutputResult.CANCELLED -> null
}
