package com.guturner.longbox.ui.logging

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.logging.constants.ApiCallAuth
import com.guturner.longbox.domain.logging.entities.AppLoggerEntry
import com.guturner.longbox.domain.logging.entities.LoggedApiCall
import com.guturner.longbox.domain.logging.entities.LoggedBody
import com.guturner.longbox.presentation.logging.states.JsonText
import com.guturner.longbox.presentation.logging.views.LogEntryViewModel
import com.guturner.longbox.ui.navigation.LongboxNavigationBar
import com.guturner.longbox.ui.navigation.NavigationActions
import kotlin.time.Instant

/** One log entry in full (#155): its details and, for a request, a curl command to repeat it and both bodies. */
@Composable
internal fun LogEntryScreen(
    viewModel: LogEntryViewModel,
    navigation: NavigationActions,
) {
    Scaffold(topBar = { LongboxNavigationBar(title = "Log Entry", navigation = navigation) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val entry = viewModel.entry
            if (entry == null) {
                Text("This entry is no longer in the log.")
            } else {
                Details(entry)
                entry.apiCall?.let { ApiCallDetails(it) }
            }
        }
    }
}

@Composable
private fun Details(entry: AppLoggerEntry) {
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${entry.levelName} · ${entry.tag}", style = MaterialTheme.typography.labelLarge, color = levelColor(entry.logLevel))
            Text(entry.message, style = MaterialTheme.typography.bodyLarge)
            Field("time", "${Instant.fromEpochMilliseconds(entry.addedAtEpochMillis)}")
            entry.fields.forEach { (name, value) -> Field(name, value) }
        }
    }
}

@Composable
private fun Field(
    name: String,
    value: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(FIELD_VALUE_WEIGHT))
    }
}

@Composable
private fun ApiCallDetails(call: LoggedApiCall) {
    HorizontalDivider()
    val session = when (call.auth) {
        ApiCallAuth.NONE -> null
        ApiCallAuth.BEARER -> "Set LONGBOX_TOKEN to an access token first: the real one isn't logged."
        ApiCallAuth.COOKIE -> "Set LONGBOX_COOKIE to the browser's cookies first: the real ones aren't logged."
    }
    Block("curl", call.toCurl(), note = session)
    Block("Request body", call.requestBody)
    if (call.status == null) Text("No response", style = MaterialTheme.typography.titleSmall) else Block("Response body", call.responseBody)
}

@Composable
private fun Block(
    title: String,
    body: LoggedBody?,
) {
    if (body == null) {
        Text("$title: none", style = MaterialTheme.typography.titleSmall)
    } else {
        Block(title, JsonText.pretty(body.text), note = "Only the start of it is kept.".takeIf { body.isTruncated })
    }
}

/** Text to read or copy, with its own copy button. */
@Composable
private fun Block(
    title: String,
    text: String,
    note: String?,
) {
    @Suppress("DEPRECATION") // Its replacement takes a different type on each platform, with no common way to make one.
    val clipboard = LocalClipboardManager.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) { Text("Copy ${title.replaceFirstChar { it.lowercase() }}") }
        }
        SelectionContainer {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                    .padding(12.dp),
            )
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** How much wider a field's value is than its name. */
private const val FIELD_VALUE_WEIGHT = 2.5f
