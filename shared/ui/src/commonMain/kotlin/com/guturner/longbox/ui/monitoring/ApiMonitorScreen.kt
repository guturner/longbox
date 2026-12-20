package com.guturner.longbox.ui.monitoring

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageRange
import com.guturner.longbox.domain.monitoring.entities.ApiLimit
import com.guturner.longbox.domain.monitoring.entities.ApiLimitStatus
import com.guturner.longbox.domain.monitoring.entities.ApiProviderUsage
import com.guturner.longbox.presentation.common.Loadable
import com.guturner.longbox.presentation.monitoring.states.ApiMonitorChart
import com.guturner.longbox.presentation.monitoring.states.ApiMonitorFormat
import com.guturner.longbox.presentation.monitoring.states.ApiMonitorState
import com.guturner.longbox.presentation.monitoring.views.ApiMonitorViewModel
import com.guturner.longbox.ui.components.BackAndHomeButtons

internal const val BAR_DETAILS_TAG = "api-bar-details"

/** The server's outside API usage against the limits in its configuration (FEAT-40), from Menu → API Monitor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApiMonitorScreen(
    viewModel: ApiMonitorViewModel,
    onBack: () -> Unit,
    onGoHome: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("API Monitor") },
                navigationIcon = { BackAndHomeButtons(onBack, onGoHome) },
                actions = {
                    IconButton(onClick = viewModel::refresh, enabled = !state.isRefreshing && state.report !is Loadable.Loading) {
                        if (state.isRefreshing) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                    }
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ApiUsageRange.entries.forEach { range ->
                FilterChip(selected = state.range == range, onClick = { viewModel.setRange(range) }, label = { Text(range.label) })
            }
        }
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

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.providers.forEach { provider ->
            FilterChip(
                selected = provider.provider == usage.provider,
                onClick = { viewModel.selectProvider(provider.provider) },
                label = { Text(provider.provider.displayName) },
                leadingIcon = { Dot(levelColor(provider.level)) },
            )
        }
    }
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
        Text("${limit.key.replaceFirstChar { it.uppercase() }} window (${limit.description})", style = MaterialTheme.typography.titleSmall)
        WindowChart(chart, state.selectedBucket, viewModel::selectBucket)
    }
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
    BarDetails(chart, state.selectedBucket)

    Text("Limits now", style = MaterialTheme.typography.titleSmall)
    state.statuses.forEach { status -> usage.limit(status.limitKey)?.let { LimitCard(usage, it, status, chart.generatedAtEpochMillis) } }
    Text(
        "Warn and block thresholds come from integrations.yml on the server and can't be changed here. At a block threshold, " +
            "Longbox holds requests back until the window frees up, so the provider's own limit is never reached.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The numbers behind the bar picked on either chart, or a hint to pick one. */
@Composable
internal fun BarDetails(
    chart: ApiMonitorChart,
    selected: Int?,
) {
    val details = selected?.let(chart::details)
    val text = if (details == null) {
        "Tap or point at a bar for its numbers."
    } else {
        val span = "${ApiMonitorFormat.ago(details.startEpochMillis, chart.generatedAtEpochMillis)}, for ${ApiMonitorFormat.span(chart.bucketMillis)}"
        val outcomes = ApiRequestOutcome.entries.mapNotNull { outcome -> details.byOutcome[outcome]?.takeIf { it > 0 }?.let { "${outcome.label} $it" } }
        val window = details.windowPeak?.let { peak -> chart.limit?.let { " · Window peaked at $peak of ${it.requests}" } }.orEmpty()
        "$span: ${details.total} requests" + outcomes.joinToString(prefix = " (", postfix = ")").takeIf { outcomes.isNotEmpty() }.orEmpty() + window
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag(BAR_DETAILS_TAG))
}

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
