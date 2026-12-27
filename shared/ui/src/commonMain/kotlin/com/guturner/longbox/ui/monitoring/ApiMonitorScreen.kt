package com.guturner.longbox.ui.monitoring

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.common.IntegrationId
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.monitoring.states.ApiMonitorFormat
import com.guturner.longbox.presentation.monitoring.states.ApiMonitorState
import com.guturner.longbox.presentation.monitoring.views.ApiMonitorViewModel
import com.guturner.longbox.ui.navigation.LongboxNavigationBar
import com.guturner.longbox.ui.navigation.NavigationActions
import com.guturner.longbox.ui.navigation.RefreshButton

internal const val PROVIDER_PICKER_TAG = "api-provider-picker"

/** Narrower than this, "Last 24 hours" and the others don't fit beside the provider. */
private val FULL_RANGE_NAMES_MIN_WIDTH = 520.dp

/** "1 h", "24 h", "7 d". */
private val ApiUsageRange.shortLabel: String
    get() = when (this) {
        ApiUsageRange.HOUR -> "1 h"
        ApiUsageRange.DAY -> "24 h"
        ApiUsageRange.WEEK -> "7 d"
    }

/** The server's outside API usage against the limits in its configuration (FEAT-40), from Settings → Debug Tools (#155). */
@Composable
internal fun ApiMonitorScreen(
    viewModel: ApiMonitorViewModel,
    navigation: NavigationActions,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            LongboxNavigationBar(
                title = "API Monitor",
                navigation = navigation,
                actions = {
                    RefreshButton(viewModel::refresh, enabled = state.report !is Loadable.Loading, isRefreshing = state.isRefreshing)
                },
            )
        },
    ) { padding ->
        ApiMonitorContent(state, viewModel, Modifier.fillMaxSize().padding(padding))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApiMonitorContent(
    state: ApiMonitorState,
    viewModel: ApiMonitorViewModel,
    modifier: Modifier = Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ProviderAndRange(state, viewModel)
        when (val report = state.report) {
            Loadable.Loading -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }

            is Loadable.Failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(report.message.text, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = viewModel::refresh) { Text("Try again") }
            }

            is Loadable.Ready -> if (report.value.providers.isEmpty()) {
                Text("No outside APIs are switched on.")
            } else {
                ReadyContent(state, viewModel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadyContent(
    state: ApiMonitorState,
    viewModel: ApiMonitorViewModel,
) {
    val usage = state.providerUsage ?: return
    val chart = state.chart ?: return
    state.refreshError?.let { Text("Couldn't refresh: ${it.text}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

    if (usage.limits.size > 1) {
        Text("Limit", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            usage.limits.forEach { limit ->
                FilterChip(selected = limit == state.limit, onClick = {
                    viewModel.selectLimit(limit.key)
                }, label = { Text("${limit.key} · ${limit.description}") })
            }
        }
    }
    if (usage.resources.size > 1) {
        Text("Resource", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.resource == null, onClick = { viewModel.selectResource(null) }, label = { Text("All") })
            usage.resources.forEach { resource ->
                FilterChip(selected = state.resource == resource, onClick = { viewModel.selectResource(resource) }, label = { Text(resource) })
            }
        }
    }

    state.limit?.let { limit ->
        WidgetDivider()
        Text("${limit.key.replaceFirstChar { it.uppercase() }} window (${limit.description})", style = MaterialTheme.typography.titleSmall)
        WindowChart(chart, state.selectedBucket, viewModel::selectBucket)
    }
    WidgetDivider()
    Text("Requests", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ApiRequestOutcome.entries.forEach { outcome ->
            FilterChip(
                selected = outcome in state.outcomes,
                onClick = { viewModel.toggleOutcome(outcome) },
                label = { Text(outcome.label) },
                leadingIcon = { Dot(outcomeColor(outcome)) },
            )
        }
    }
    RequestsChart(chart, state.selectedBucket, viewModel::selectBucket)

    WidgetDivider()
    Text("Limits now", style = MaterialTheme.typography.titleSmall)
    state.statuses.forEach { status -> usage.limit(status.limitKey)?.let { LimitCard(usage, it, status, chart.generatedAtEpochMillis) } }
    Text(
        "Warn and block thresholds come from integrations.yml on the server and can't be changed here. At a block threshold, " +
            "Longbox holds requests back until the window frees up, so the provider's own limit is never reached.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Which provider, and how far back, on one line. A phone's gets the ranges' short names to fit. */
@Composable
private fun ProviderAndRange(
    state: ApiMonitorState,
    viewModel: ApiMonitorViewModel,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val isNarrow = maxWidth < FULL_RANGE_NAMES_MIN_WIDTH
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            state.providerUsage?.let { ProviderPicker(it, state.providers, viewModel::selectProvider, Modifier.weight(1f, fill = false)) }
            ApiUsageRange.entries.forEach { range ->
                FilterChip(
                    selected = state.range == range,
                    onClick = { viewModel.setRange(range) },
                    label = { Text(if (isNarrow) range.shortLabel else range.label, maxLines = 1) },
                    modifier = Modifier.semantics { contentDescription = range.label },
                )
            }
        }
    }
}

/** The provider shown, as a drop-down, each with a dot for how near its limits it is. */
@Composable
private fun ProviderPicker(
    shown: ApiProviderUsage,
    providers: List<ApiProviderUsage>,
    onSelect: (IntegrationId) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { isOpen = true }, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.testTag(PROVIDER_PICKER_TAG)) {
            Dot(levelColor(shown.level))
            Text(shown.provider.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose a provider")
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            providers.forEach { provider ->
                DropdownMenuItem(
                    text = { Text(provider.provider.displayName) },
                    leadingIcon = { Dot(levelColor(provider.level)) },
                    onClick = {
                        isOpen = false
                        onSelect(provider.provider)
                    },
                )
            }
        }
    }
}

/** The menu's thin line, with room around it, between one part of the page and the next. */
@Composable
private fun WidgetDivider() = HorizontalDivider(Modifier.padding(vertical = 12.dp))

/** One limit as it stands: how much is used, against its warn and block thresholds, and who counted. */
@Composable
internal fun LimitCard(
    usage: ApiProviderUsage,
    limit: ApiLimit,
    status: ApiLimitStatus,
    nowEpochMillis: Long,
) {
    val level = usage.levelOf(status)
    val color = levelColor(level)
    Card(Modifier.fillMaxWidth().testTag("limit-${limit.key}-${status.resource ?: "all"}")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Dot(color)
                Text(
                    listOfNotNull(limit.key.replaceFirstChar { it.uppercase() }, status.resource).joinToString(" · "),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text("${status.used} of ${limit.requests}", style = MaterialTheme.typography.titleSmall, color = color)
            }
            Gauge(limit, status.used, color)
            Text(
                listOfNotNull(
                    limit.description,
                    "warn at ${limit.warnAt}, block at ${limit.blockAt}",
                    status.source.label,
                    status.resetsAtEpochMillis?.let { "frees up ${ApiMonitorFormat.until(it, nowEpochMillis)}" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** [used] of [limit] as a bar, with ticks at its warn and block thresholds. */
@Composable
private fun Gauge(
    limit: ApiLimit,
    used: Int,
    color: Color,
) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val block = MaterialTheme.colorScheme.error
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        drawRect(track, Offset.Zero, size)
        drawRect(color, Offset.Zero, Size(size.width * (used.toFloat() / limit.requests).coerceIn(0f, 1f), size.height))
        listOf(limit.warnAt to WarnColor, limit.blockAt to block).forEach { (at, tick) ->
            val x = size.width * at / limit.requests
            drawRect(tick, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        }
    }
}

@Composable
private fun Dot(color: Color) {
    Canvas(Modifier.size(10.dp)) { drawCircle(color) }
}
