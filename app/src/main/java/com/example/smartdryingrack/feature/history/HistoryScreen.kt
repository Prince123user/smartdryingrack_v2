package com.example.smartdryingrack.feature.history

import com.example.smartdryingrack.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.data.repository.TemperaturePoint
import com.example.smartdryingrack.feature.alerts.*
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun HistoryRoute(viewModel: HistoryViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HistoryScreen(state)
}

@Composable
fun HistoryScreen(state: HistoryUiState) {
    val context = LocalContext.current
    // 0 = today, 1 = last 7 days, 2 = last 30 days.
    var range by rememberSaveable { mutableStateOf(0) }
    val day = 24 * 60 * 60 * 1000L
    val start = when (range) {
        1 -> System.currentTimeMillis() - 7 * day
        2 -> System.currentTimeMillis() - 30 * day
        else -> LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
    val points = state.temperatures.filter { it.timestamp >= start }
    ScreenColumn {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(stringResource(R.string.history_today) to Icons.Outlined.Today, stringResource(R.string.history_week) to Icons.Outlined.DateRange, stringResource(R.string.history_month) to Icons.Outlined.CalendarMonth)
                .forEachIndexed { index, (label, icon) ->
                    NeonAction(label, icon, { range = index }, modifier = Modifier.weight(1f),
                        accent = if (range == index) AppColors.Primary else AppColors.TextSecondary)
                }
        }
        RackHero(com.example.smartdryingrack.domain.model.RackState.UNKNOWN, showPosition = false)
        Text(stringResource(R.string.history_temperature_c), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        TemperatureChart(points)
        Text(stringResource(R.string.history_measurements_are_saved_every_five),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        Text(stringResource(R.string.history_last_30_days), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MonthStat(stringResource(R.string.stat_rain_saves), state.month.rainRetractions, Modifier.weight(1f))
            MonthStat(stringResource(R.string.history_auto_moves), state.month.automaticMoves, Modifier.weight(1f))
            MonthStat(stringResource(R.string.history_dry_loads), state.month.dryLoads, Modifier.weight(1f))
        }
        state.month.averageDryingMinutes?.let { minutes ->
            Text(stringResource(R.string.history_average_dry_time, minutes / 60, minutes % 60),
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
        Text(stringResource(R.string.history_rack_activity), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (state.recent.isEmpty()) NeonFeatureRow(stringResource(R.string.history_no_activity_yet), stringResource(R.string.history_connect_your_rack_to_start), Icons.Outlined.History)
        state.recent.take(100).forEach { event ->
            key(event.id) {
                NeonFeatureRow(stringResource(event.type.titleRes()), eventTime(context, event.timestamp), event.type.eventIcon(),
                    accent = event.type.severity.color())
            }
        }
    }
}

@Composable
private fun MonthStat(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = AppColors.Primary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = AppColors.TextSecondary)
    }
}

@Composable
fun TemperatureChart(points: List<TemperaturePoint>) {
    val cyan = AppColors.Primary
    val grid = AppColors.Border
    GlassCard(Modifier.fillMaxWidth()) {
        if (points.size < 2) {
            Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NeonIcon(Icons.AutoMirrored.Outlined.ShowChart, modifier = Modifier.size(54.dp))
                Text(stringResource(R.string.history_waiting_for_temperature_history), fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text(stringResource(R.string.history_connect_your_rack_the_trend),
                    color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } else {
            val low = points.minOf { it.celsius } - 1f
            val high = points.maxOf { it.celsius } + 1f
            Text(String.format(java.util.Locale.getDefault(), "%.1f°C · latest reading", points.last().celsius), color = cyan, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().height(170.dp)) {
                Column(Modifier.width(36.dp).fillMaxHeight().padding(vertical = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    repeat(5) { index ->
                        Text(String.format(java.util.Locale.getDefault(), "%.0f", high - (high - low) * index / 4f),
                            style = MaterialTheme.typography.labelSmall, color = AppColors.TextSecondary)
                    }
                }
                Canvas(Modifier.weight(1f).fillMaxHeight().padding(vertical = 12.dp)) {
                    repeat(5) { row ->
                        val y = size.height * row / 4f
                        drawLine(grid.copy(alpha = .55f), Offset(0f, y), Offset(size.width, y), .6.dp.toPx())
                    }
                    val duration = (points.last().timestamp - points.first().timestamp).coerceAtLeast(1).toFloat()
                    val line = Path()
                    val positions = points.map { Offset((it.timestamp - points.first().timestamp) / duration * size.width,
                        size.height * (1f - (it.celsius - low) / (high - low))) }
                    positions.forEachIndexed { index, position -> if (index == 0) line.moveTo(position.x, position.y) else line.lineTo(position.x, position.y) }
                    val fill = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                    drawPath(fill, Brush.verticalGradient(listOf(cyan.copy(alpha = .28f), Color.Transparent)))
                    drawPath(line, cyan.copy(alpha = .14f), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
                    drawPath(line, cyan, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                    val last = positions.last()
                    drawCircle(cyan.copy(alpha = .16f), 8.dp.toPx(), last)
                    drawCircle(cyan, 3.dp.toPx(), last)
                }
            }
            val formatter = java.time.format.DateTimeFormatter.ofPattern("MMM d HH:mm")
            fun time(timestamp: Long) = formatter.format(java.time.Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(time(points.first().timestamp), style = MaterialTheme.typography.labelSmall, color = AppColors.TextSecondary)
                Text(time(points.last().timestamp), style = MaterialTheme.typography.labelSmall, color = AppColors.TextSecondary)
            }
        }
    }
}
