package com.example.smartdryingrack.feature.home

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.smartdryingrack.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.domain.model.*
import kotlin.math.roundToInt

@Composable
fun HomeRoute(onConnect: () -> Unit = {}, onControl: () -> Unit = {}, onHouseLights: () -> Unit = {}, viewModel: HomeViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val likelyDry by viewModel.likelyDry.collectAsStateWithLifecycle()
    HomeScreen(state, onConnect, onControl, viewModel::retract, message, viewModel::setAutoMode, onHouseLights, likelyDry)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(state: HomeUiState, onConnect: () -> Unit = {}, onControl: () -> Unit = {},
               onRetract: () -> Unit = {}, message: String? = null, onAutoModeChange: ((Boolean) -> Unit)? = null, onHouseLights: () -> Unit = {},
               likelyDry: Boolean = false) {
    val sensors = state.sensorData?.takeIf { it.isValid }
    val online = state.connection == ConnectionState.ONLINE
    val haptic = LocalHapticFeedback.current
    ScreenColumn(wide = true) {
      AdaptivePanes(start = {
        // 1. Is the rack connected, and how?
        DeviceConnectionCard(state.connection, onConnect)
        // 2. Where is the rack, and what is it doing?
        RackHero(state.rackState, showPosition = false)
        RackStatusCard(state.rackState, state.rainConfirmed, null)
      }, end = {
        // 3. Is it safe to dry?
        DryingConditions(state, sensors, online)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = if (androidx.compose.ui.platform.LocalConfiguration.current.fontScale > 1.3f) 1 else 3) {
            MiniSensor(stringResource(R.string.sensor_temperature), sensors?.let { "${it.temperature.roundToInt()}°C" } ?: "—", Icons.Outlined.Thermostat,
                AppColors.Temperature, Modifier.weight(1f))
            MiniSensor(stringResource(R.string.sensor_humidity), sensors?.let { "${it.humidity.roundToInt()}%" } ?: "—", Icons.Outlined.WaterDrop,
                AppColors.Humidity, Modifier.weight(1f))
            MiniSensor(stringResource(R.string.sensor_rain_status), when {
                sensors == null -> "—"; sensors.rainDetected -> stringResource(R.string.home_rain_status_wet); else -> stringResource(R.string.sensor_no_rain) },
                Icons.Outlined.Cloud, if (sensors?.rainDetected == true) AppColors.Warning else AppColors.Primary, Modifier.weight(1f))
        }
        // 4. One main action that fits the situation.
        when (homePrimary(state)) {
            HomePrimary.CONNECT -> NeonAction(stringResource(R.string.home_connect), Icons.Outlined.Link, onConnect, modifier = Modifier.fillMaxWidth())
            HomePrimary.RETRACT -> NeonAction(stringResource(R.string.home_retract), Icons.Outlined.KeyboardDoubleArrowDown,
                { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onRetract() }, modifier = Modifier.fillMaxWidth())
            HomePrimary.RETRACT_URGENT -> Button(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onRetract() },
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Warning, contentColor = AppColors.Background),
                modifier = Modifier.fillMaxWidth().heightIn(min = Dimens.ButtonHeight)) {
                Icon(Icons.Outlined.Umbrella, contentDescription = null); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.home_retract_urgent), fontWeight = FontWeight.Bold)
            }
            HomePrimary.MOVING -> NeonAction(stringResource(R.string.home_moving), Icons.Outlined.Sync, {}, enabled = false, modifier = Modifier.fillMaxWidth())
            HomePrimary.OPEN_CONTROLS -> NeonAction(stringResource(R.string.home_open_controls), Icons.Outlined.Tune, onControl, modifier = Modifier.fillMaxWidth())
        }
        message?.let { Text(it, color = AppColors.Primary, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        if (!online) Text(stringResource(if (sensors != null) R.string.home_offline_stale else R.string.home_offline_none),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        NeonToggleRow(stringResource(if (state.rackMode == RackMode.AUTO) R.string.home_auto_on else R.string.home_auto_off),
            stringResource(if (state.rackMode == RackMode.AUTO) R.string.home_auto_on_body else R.string.home_auto_off_body),
            Icons.Outlined.Settings, checked = state.rackMode == RackMode.AUTO, onChange = onAutoModeChange ?: { onControl() })
        if (sensors?.clothesDryPercentage != null) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_dryness, sensors.clothesDryPercentage), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { sensors.clothesDryPercentage / 100f }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.home_dryness_target, state.dryThreshold), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        } else if (likelyDry && online) {
            GlassCard(Modifier.fillMaxWidth(), AppColors.Success) {
                Text(stringResource(R.string.home_probably_dry), fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
                Text(stringResource(R.string.home_probably_dry_body), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        }
        NeonFeatureRow(stringResource(R.string.home_house_lights), stringResource(R.string.home_house_lights_body), Icons.Outlined.Lightbulb, onHouseLights)
      })
    }
}

/** A one-line answer to "is it safe to dry?", with an icon and words, not colour alone. */
@Composable
private fun DryingConditions(state: HomeUiState, sensors: SensorData?, online: Boolean) {
    val rainNow = state.rainConfirmed || sensors?.rainDetected == true
    val forecast = state.rainForecast
    val (icon, color, text) = when {
        rainNow -> Triple(Icons.Outlined.Umbrella, AppColors.Warning, stringResource(R.string.home_rain_now))
        forecast != null -> Triple(Icons.Outlined.Cloud, AppColors.Warning, stringResource(R.string.home_rain_forecast, forecast))
        !online || sensors == null -> Triple(Icons.Outlined.CloudOff, AppColors.TextSecondary, stringResource(R.string.home_no_readings))
        else -> Triple(Icons.Outlined.WbSunny, AppColors.Success, stringResource(R.string.home_good))
    }
    GlassCard(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, color) {
        Text(stringResource(R.string.home_conditions), style = MaterialTheme.typography.labelMedium, color = AppColors.TextSecondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, contentDescription = null, tint = color)
            Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = AppColors.TextPrimary)
        }
        state.weather?.takeIf { state.rainThreshold != null && !it.isSimulated && forecast == null }?.let {
            Text(stringResource(R.string.home_forecast, it.rainProbability), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
    }
}

@Composable
private fun MiniSensor(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, modifier: Modifier) {
    GlassCard(modifier, color) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth(), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(8.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = AppColors.TextSecondary)
        }
    }
}

@Preview(name = "Home • offline", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun HomePreview() { SmartDryingRackTheme { HomeScreen(HomeUiState()) } }
