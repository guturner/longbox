package com.guturner.longbox.ui.monitoring

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.guturner.longbox.domain.monitoring.constants.ApiRequestOutcome
import com.guturner.longbox.domain.monitoring.constants.ApiUsageLevel
import com.guturner.longbox.presentation.monitoring.states.ApiMonitorChart
import com.guturner.longbox.presentation.monitoring.states.ApiMonitorFormat

internal const val WINDOW_CHART_TAG = "api-window-chart"
internal const val REQUESTS_CHART_TAG = "api-requests-chart"

/** The warn threshold's colour, in light and dark alike. */
internal val WarnColor = Color(0xFFF9A825)

@Composable
internal fun levelColor(level: ApiUsageLevel?): Color = when (level) {
    ApiUsageLevel.BLOCK -> MaterialTheme.colorScheme.error
    ApiUsageLevel.WARN -> WarnColor
    else -> MaterialTheme.colorScheme.primary
}

@Composable
internal fun outcomeColor(outcome: ApiRequestOutcome): Color = when (outcome) {
    ApiRequestOutcome.SUCCEEDED -> MaterialTheme.colorScheme.primary
    ApiRequestOutcome.RATE_LIMITED -> MaterialTheme.colorScheme.error
    ApiRequestOutcome.FAILED -> MaterialTheme.colorScheme.tertiary
    ApiRequestOutcome.HELD_BACK -> MaterialTheme.colorScheme.outline
}

/** Which bar [x] falls in, of [count] across [width]. */
internal fun barAt(
    x: Float,
    width: Float,
    count: Int,
): Int? = if (count <= 0 || width <= 0f || x < 0f || x >= width) null else (x / width * count).toInt().coerceIn(0, count - 1)

/** Tapping a bar, or pointing at it with a mouse, tells [onSelect] which one (FEAT-40). */
private fun Modifier.selectsBars(
    count: Int,
    onSelect: (Int?) -> Unit,
): Modifier = pointerInput(count) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull() ?: continue
            if (event.type == PointerEventType.Press || event.type == PointerEventType.Move || event.type == PointerEventType.Enter) {
                barAt(change.position.x, size.width.toFloat(), count)?.let(onSelect)
            }
        }
    }
}

/**
 * The limit's window over the range (FEAT-40): its fullest moment in each bar as a line, against its warn and block
 * thresholds as fixed dashed lines, which come from the server's configuration. Points past warn and block take
 * their colours.
 */
@Composable
internal fun WindowChart(
    chart: ApiMonitorChart,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val limit = chart.limit ?: return
    val window = chart.window.orEmpty()
    val onSelectLatest = rememberUpdatedState(onSelect)
    val lineColor = MaterialTheme.colorScheme.primary
    val blockColor = MaterialTheme.colorScheme.error
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val selectionColor = MaterialTheme.colorScheme.onSurfaceVariant
    val top = maxOf(window.maxOrNull() ?: 0, limit.blockAt).let { it + it / 10 + 1 }
    val peak = window.maxOrNull() ?: 0
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .testTag(WINDOW_CHART_TAG)
                .semantics {
                    contentDescription = "${limit.key} window: peaked at $peak of ${limit.requests}; warns at ${limit.warnAt}, blocks at ${limit.blockAt}"
                }
                .selectsBars(window.size) { onSelectLatest.value(it) },
        ) {
            fun y(value: Int) = size.height - size.height * value / top
            val step = if (window.isEmpty()) 0f else size.width / window.size
            drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height))
            dashed(WarnColor, y(limit.warnAt))
            dashed(blockColor, y(limit.blockAt))
            selected?.takeIf { it in window.indices }?.let { index ->
                drawRect(selectionColor.copy(alpha = 0.12f), Offset(index * step, 0f), Size(step, size.height))
            }
            if (window.isNotEmpty()) {
                val path = Path()
                window.forEachIndexed { i, value ->
                    val point = Offset(i * step + step / 2, y(value))
                    if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx()))
                window.forEachIndexed { i, value ->
                    val color = when (limit.levelOf(value)) {
                        ApiUsageLevel.BLOCK -> blockColor
                        ApiUsageLevel.WARN -> WarnColor
                        ApiUsageLevel.OK -> null
                    }
                    color?.let { drawCircle(it, 3.dp.toPx(), Offset(i * step + step / 2, y(value))) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend(WarnColor, "Warn at ${limit.warnAt}")
            Legend(blockColor, "Block at ${limit.blockAt}")
            Legend(lineColor, "In window, ${chart.windowScope}")
        }
        AxisLabels(chart)
    }
}

/** Requests in each bar, stacked by outcome, for the chosen resource and outcomes (FEAT-40). */
@Composable
internal fun RequestsChart(
    chart: ApiMonitorChart,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val onSelectLatest = rememberUpdatedState(onSelect)
    val colors = ApiRequestOutcome.entries.associateWith { outcomeColor(it) }
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val selectionColor = MaterialTheme.colorScheme.onSurfaceVariant
    val top = (chart.bars.maxOfOrNull { it.values.sum() } ?: 0).coerceAtLeast(1)
    val total = chart.bars.sumOf { it.values.sum() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(120.dp)
                .testTag(REQUESTS_CHART_TAG)
                .semantics { contentDescription = "$total requests, at most $top in one bar" }
                .selectsBars(chart.bars.size) { onSelectLatest.value(it) },
        ) {
            val step = if (chart.bars.isEmpty()) 0f else size.width / chart.bars.size
            val gap = (step * 0.15f).coerceAtMost(2.dp.toPx())
            drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height))
            selected?.takeIf { it in chart.bars.indices }?.let { index ->
                drawRect(selectionColor.copy(alpha = 0.12f), Offset(index * step, 0f), Size(step, size.height))
            }
            chart.bars.forEachIndexed { i, bar ->
                var bottom = size.height
                ApiRequestOutcome.entries.forEach { outcome ->
                    val count = bar[outcome] ?: 0
                    if (count > 0) {
                        val height = size.height * count / top
                        drawRect(colors.getValue(outcome), Offset(i * step + gap / 2, bottom - height), Size((step - gap).coerceAtLeast(1f), height))
                        bottom -= height
                    }
                }
            }
        }
        AxisLabels(chart)
    }
}

@Composable
private fun AxisLabels(chart: ApiMonitorChart) {
    val first = chart.bucketStarts.firstOrNull() ?: return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(ApiMonitorFormat.ago(first, chart.generatedAtEpochMillis), style = MaterialTheme.typography.labelSmall)
        Text("now", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun Legend(
    color: Color,
    label: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("■", color = color, style = MaterialTheme.typography.labelSmall)
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

private fun DrawScope.dashed(
    color: Color,
    y: Float,
) = drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
