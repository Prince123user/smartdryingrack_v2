package com.example.smartdryingrack.feature.lighting

import com.example.smartdryingrack.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.smartdryingrack.core.designsystem.*
import com.example.smartdryingrack.data.repository.*
import com.example.smartdryingrack.domain.model.*
import kotlinx.coroutines.awaitCancellation
import kotlin.math.roundToInt

interface LightingActions {
    fun refresh()
    fun power(zone: LightingZone, enabled: Boolean)
    fun brightness(zone: LightingZone, percent: Int)
    fun retry(zone: LightingZone)
    fun discard(zone: LightingZone)
}

@Composable
fun HouseLightsRoute(onConnectionSettings: () -> Unit = {}, viewModel: HouseLightsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.activate()
            try { awaitCancellation() } finally { viewModel.deactivate() }
        }
    }
    HouseLightsScreen(state, viewModel, onConnectionSettings)
}

@Composable
fun HouseLightsScreen(state: HouseLightingState, actions: LightingActions, onConnectionSettings: () -> Unit = {}) {
    ScreenColumn {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.house_lights_six_independent_dimmable_leds), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary)
            TextButton(onClick = actions::refresh, enabled = state.connection !in setOf(LightingConnection.DISCONNECTED, LightingConnection.LOADING) &&
                state.zones.values.none { it.busy }) { Text(stringResource(R.string.house_lights_refresh_lights)) }
        }
        Text(when (state.connection) {
            LightingConnection.DISCONNECTED -> stringResource(R.string.house_lights_connect_your_rack_to_load)
            LightingConnection.LOADING -> stringResource(R.string.house_lights_reading_lighting_state_from_the)
            LightingConnection.READY -> stringResource(R.string.house_lights_lighting_connected_actual_device_readings)
            LightingConnection.ERROR -> when (state.problem) {
                LightingProblem.WIFI_UNAVAILABLE -> stringResource(R.string.house_lights_wi_fi_unavailable_waiting_to)
                LightingProblem.UNREACHABLE -> stringResource(R.string.house_lights_rack_unreachable_retrying_automatically)
                else -> stringResource(R.string.house_lights_lighting_service_unavailable_retrying_automatically)
            }
            LightingConnection.UNSUPPORTED -> stringResource(R.string.house_lights_lighting_enabled_firmware_required)
        }, color = if (state.connection == LightingConnection.ERROR) AppColors.Warning else AppColors.Primary,
            style = MaterialTheme.typography.bodyMedium)
        if (state.connection == LightingConnection.LOADING) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary) }
        if (state.connection == LightingConnection.ERROR && state.lastSyncedAt != null) {
            Text(stringResource(R.string.house_lights_last_confirmed_readings_may_be), style = MaterialTheme.typography.bodySmall, color = AppColors.Warning)
        }
        if (state.connection in setOf(LightingConnection.DISCONNECTED, LightingConnection.ERROR, LightingConnection.UNSUPPORTED)) {
            OutlinedButton(onClick = onConnectionSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.control_connection_settings))
            }
        }
        StatusLightCard(state.indicator, hardwareEnabled = state.indicatorHardwareEnabled,
            stale = state.connection != LightingConnection.READY)
        Text(stringResource(R.string.house_lights_house_zones), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
        LightingZone.entries.forEach { id ->
            key(id) {
                val zone = state.zones.getValue(id)
                ZoneLightCard(id, zone, state.connection, actions)
            }
        }
        Text(stringResource(R.string.house_lights_off_retains_the_chosen_brightness),
            style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
    }
}

@Composable
private fun StatusLightCard(indicator: SystemStatusLight?, hardwareEnabled: Boolean?, stale: Boolean) {
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NeonIcon(Icons.Outlined.Info)
            Column {
                Text(stringResource(R.string.house_lights_system_status_light), fontWeight = FontWeight.Bold, color = AppColors.TextPrimary)
                Text(stringResource(R.string.house_lights_automatic_rgb_esp32_controlled_read), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (indicator == null) {
            Text(when (hardwareEnabled) {
                false -> stringResource(R.string.house_lights_rgb_output_disabled_in_firmware)
                true -> stringResource(R.string.house_lights_rgb_output_enabled_actual_state)
                null -> stringResource(R.string.house_lights_device_state_and_meaning_not)
            }, color = AppColors.TextPrimary, fontWeight = FontWeight.SemiBold)
            if (hardwareEnabled == false) Text(stringResource(R.string.house_lights_confirm_the_rgb_led_s),
                color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp))
            if (stale && hardwareEnabled != null) Text(stringResource(R.string.house_lights_last_reported_configuration_reconnect_to),
                color = AppColors.Warning, style = MaterialTheme.typography.bodySmall)
        } else {
            ColorSwatch(indicator.settings.rgb, Modifier.fillMaxWidth().height(44.dp), stringResource(R.string.house_lights_device_reported_status_color))
            Spacer(Modifier.height(8.dp))
            Text(indicator.description, color = AppColors.TextPrimary, fontWeight = FontWeight.SemiBold)
            Text("${indicator.meaning} · pattern: ${indicator.pattern}", style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            Text("${indicator.settings.rgb.hex} · ${indicator.settings.outputDescription}", style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            if (stale) Text(stringResource(R.string.house_lights_last_confirmed_status_may_be), color = AppColors.Warning, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ZoneLightCard(id: LightingZone, zone: ZoneLightingState, connection: LightingConnection,
                          actions: LightingActions) {
    val selected = zone.selected
    val editable = connection == LightingConnection.READY && zone.confirmed?.available == true && !zone.busy
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NeonIcon(Icons.Outlined.Lightbulb)
            Column(Modifier.weight(1f)) {
                Text(id.label, style = MaterialTheme.typography.titleMedium, color = AppColors.TextPrimary, fontWeight = FontWeight.Bold)
                Text(when (connection) {
                    LightingConnection.READY -> if (zone.confirmed?.available == false) stringResource(R.string.house_lights_pwm_output_unavailable) else stringResource(R.string.ev_device_connected_t)
                    LightingConnection.LOADING -> stringResource(R.string.house_lights_checking_connection)
                    LightingConnection.UNSUPPORTED -> stringResource(R.string.house_lights_firmware_support_unavailable)
                    LightingConnection.DISCONNECTED -> stringResource(R.string.house_lights_disconnected)
                    LightingConnection.ERROR -> stringResource(R.string.house_lights_connection_error)
                }, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
            val stateNotReported = stringResource(R.string.house_lights_device_state_not_reported)
            val stateSelected = stringResource(if (selected?.power == true) R.string.house_lights_selected_on else R.string.house_lights_selected_off)
            val stateConfirmed = stringResource(if (selected?.power == true) R.string.house_lights_confirmed_on else R.string.house_lights_confirmed_off)
            Switch(checked = selected?.power == true, onCheckedChange = { actions.power(id, it) }, enabled = editable,
                modifier = Modifier.semantics {
                    contentDescription = "${id.label} power"
                    stateDescription = when {
                        selected == null -> stateNotReported
                        zone.pending != null -> stateSelected
                        else -> stateConfirmed
                    }
                })
        }
        Spacer(Modifier.height(12.dp))
        Text(if (zone.confirmed?.available == false) stringResource(R.string.house_lights_output_unavailable_check_device_driver) else selected?.outputDescription ?: stringResource(R.string.house_lights_power_and_output_not_reported), color = AppColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall)
        Text("Brightness: ${selected?.brightness?.let { "$it%" } ?: "—%"}", color = AppColors.TextPrimary,
            modifier = Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
        val brightnessNotReported = stringResource(R.string.device_not_reported)
        Slider(value = selected?.brightness?.toFloat() ?: 0f, onValueChange = { actions.brightness(id, it.roundToInt()) },
            valueRange = 0f..100f, enabled = editable, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
                contentDescription = "${id.label} brightness"
                stateDescription = selected?.let { "${it.brightness} percent${if (zone.pending != null) ", pending" else ", confirmed"}" } ?: brightnessNotReported
            })
        zone.confirmed?.takeIf { it.available }?.settings?.let {
            Text(stringResource(if (connection == LightingConnection.READY) R.string.house_lights_confirmed_summary else R.string.house_lights_stale_summary,
                stringResource(if (it.power) R.string.house_lights_on else R.string.house_lights_off), it.brightness),
                style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
        zone.pending?.let {
            Text(when (it.phase) {
                LightCommandPhase.DEBOUNCING -> stringResource(R.string.house_lights_pending_selection_waiting_for_changes)
                LightCommandPhase.SENDING -> stringResource(R.string.house_lights_sending_queued_awaiting_acceptance)
                LightCommandPhase.CONFIRMING -> stringResource(R.string.house_lights_accepted_waiting_for_confirmed_device)
                LightCommandPhase.FAILED -> stringResource(R.string.house_lights_selection_is_unconfirmed_review_device)
            }, style = MaterialTheme.typography.bodySmall, color = AppColors.Warning, modifier = Modifier.padding(top = 6.dp))
        }
        zone.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AppColors.Danger, modifier = Modifier.padding(top = 6.dp)) }
        if (zone.pending?.phase == LightCommandPhase.FAILED) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { actions.retry(id) }, enabled = editable) { Text("Retry ${id.label}") }
                TextButton(onClick = { actions.discard(id) }) { Text(stringResource(R.string.house_lights_discard_selection)) }
            }
        }
    }
}

@Composable
private fun ColorSwatch(rgb: Rgb, modifier: Modifier, label: String) {
    Box(modifier.background(Color(rgb.r, rgb.g, rgb.b), RoundedCornerShape(8.dp))
        .border(1.dp, AppColors.Border, RoundedCornerShape(8.dp)).semantics {
            contentDescription = "$label ${rgb.hex}, red ${rgb.r}, green ${rgb.g}, blue ${rgb.b}"
        })
}
